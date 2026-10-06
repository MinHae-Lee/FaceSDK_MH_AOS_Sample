package com.alchera.facesdk.device.license.fido;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

//
// 관리자 앱용 T110 세션 (부록 C). case2 TrustKeyReader 에서 등록/조회를 분리하고 setPIN 을 더했다.
//   getInfo → setPin(0x03) → register(getPinToken → makeCredential) → assertion(credId → signCount)
// 슬롯 모델 (case3 S1~S5) : pinToken → registerResident(rk=true)×N / credsMetadata·enumerate·delete (0x41 credentialMgmtPreview)
//   → assertionAny(1 의 credId 목록) 로 남은 슬롯 1개를 찾는다. 토큰은 pinToken() 이 이 세션에 보관한다.
// - rpId 는 고객사 앱(case2)과 같은 고정 문자열이어야 한다 (다르면 기기에서 0x2E).
// - PIN 은 로그·저장하지 않는다.
// - UI 스레드에서 부르지 말 것 (터치 대기 동안 블록된다).
//
public final class TrustKeyAdmin implements AutoCloseable {

    public interface PinProvider { String requestPin(int retries, String reason); }

    public static final String RP_ID = "alchera.facesdk.local";

    private static final int CTAP_MAKE_CREDENTIAL = 0x01;
    private static final int CTAP_GET_ASSERTION = 0x02;
    private static final int CTAP_GET_INFO = 0x04;
    private static final int CTAP_CLIENT_PIN = 0x06;
    private static final int PIN_SUB_GET_RETRIES = 0x01;
    private static final int PIN_SUB_GET_KEY_AGREEMENT = 0x02;
    private static final int PIN_SUB_SET_PIN = 0x03;
    private static final int PIN_SUB_GET_PIN_TOKEN = 0x05;
    // T110 은 FIDO_2_1_PRE 라 CTAP 2.1 의 0x0A 대신 preview 명령 0x41 을 쓴다 (getInfo options.credentialMgmtPreview)
    private static final int CTAP_CRED_MGMT_PREVIEW = 0x41;
    private static final int CM_SUB_GET_CREDS_METADATA = 0x01;
    private static final int CM_SUB_ENUMERATE_CREDS_BEGIN = 0x04;
    private static final int CM_SUB_ENUMERATE_CREDS_NEXT = 0x05;
    private static final int CM_SUB_DELETE_CREDENTIAL = 0x06;
    public static final int TOUCH_TIMEOUT_MS = 30000;

    public static final class CtapException extends IOException {
        public final String step;
        public final int status;

        CtapException(String step, int status) {
            super(step + " status=0x" + String.format("%02x", status) + " (" + statusName(status) + ")");
            this.step = step;
            this.status = status;
        }
    }

    public static final class Info {
        public Map<?, ?> options;
        public Object versions;
        public byte[] aaguid;
        public int protocol;             // 쓸 pinUvAuthProtocol (1 또는 2)
        public int maxCredCountInList;   // 0x07 maxCredentialCountInList (없으면 -1)
        public int maxCredIdLength;      // 0x08 maxCredentialIdLength (없으면 -1)

        public boolean clientPin() { return Boolean.TRUE.equals(options.get("clientPin")); }
        public boolean rk() { return Boolean.TRUE.equals(options.get("rk")); }
        public boolean credMgmtPreview() { return Boolean.TRUE.equals(options.get("credentialMgmtPreview")); }
    }

    // 0x41 sub 0x01 응답
    public static final class Metadata {
        public int existing;             // 0x01 existingResidentCredentialsCount (전체 RP 합)
        public int maxRemaining;         // 0x02 maxPossibleRemainingResidentCredentialsCount
    }

    public static final class Assertion {
        public byte[] credId;
        public long signCount;           // authData 33..36, big-endian uint32
        public int flags;                // authData 32 (0x01 UP, 0x04 UV)
    }

    private final CtapHid hid;
    private PinUvProtocol tokenProto;    // pinToken() 으로 받은 토큰과 그 프로토콜 (PIN 은 보관하지 않는다)
    private byte[] token;

    public TrustKeyAdmin(UsbManager mgr, UsbDevice dev) throws IOException {
        hid = new CtapHid(mgr, dev);
        hid.init();
    }

    public String describe(UsbDevice dev) {
        return "vid=0x" + String.format("%04x", dev.getVendorId())
                + " pid=0x" + String.format("%04x", dev.getProductId())
                + " name=" + dev.getProductName() + " hid_if=" + hid.interfaceId();
    }

    @Override
    public void close() {
        hid.close();
    }

    public Info getInfo() throws IOException {
        Map<Object, Object> m = call("getInfo", CTAP_GET_INFO, null, 3000);
        Info i = new Info();
        i.versions = m.get(1L);
        i.aaguid = (byte[]) m.get(3L);
        i.options = m.get(4L) instanceof Map ? (Map<?, ?>) m.get(4L) : new LinkedHashMap<>();
        i.protocol = pickProtocol(m.get(6L));
        i.maxCredCountInList = m.get(7L) instanceof Long ? ((Long) m.get(7L)).intValue() : -1;
        i.maxCredIdLength = m.get(8L) instanceof Long ? ((Long) m.get(8L)).intValue() : -1;
        return i;
    }

    // authenticatorClientPIN setPIN (CTAP 2.1 §6.5.5.5). PIN 이 없는 키(clientPin=false)에서만 성공한다 (있으면 0x35/0x31 계열)
    //   newPinEnc = enc(PIN UTF-8 을 64B 로 0 패딩), pinUvAuthParam = authenticate(shared, newPinEnc)
    public void setPin(int protocol, String pin) throws IOException {
        byte[] pb = pin.getBytes(StandardCharsets.UTF_8);
        if (pb.length < 4 || pb.length > 63) throw new IOException("PIN 은 4~63바이트");
        PinUvProtocol proto = new PinUvProtocol(protocol);
        Map<Object, Object> platformKey = keyAgreement(proto);
        byte[] newPinEnc;
        byte[] param;
        try {
            newPinEnc = proto.encrypt(Arrays.copyOf(pb, 64));
            param = proto.authenticate(proto.sharedHmacKey(), newPinEnc);
        } catch (GeneralSecurityException e) {
            throw new IOException("setPIN 암호화 실패: " + e);
        }
        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, proto.version);
        req.put(2, PIN_SUB_SET_PIN);
        req.put(3, platformKey);
        req.put(4, param);
        req.put(5, newPinEnc);
        call("setPIN", CTAP_CLIENT_PIN, Cbor.encode(req), 5000);
    }

    public int pinRetries(int protocol) throws IOException {
        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, protocol);
        req.put(2, PIN_SUB_GET_RETRIES);
        Object r = call("getPinRetries", CTAP_CLIENT_PIN, Cbor.encode(req), 3000).get(3L);
        return r instanceof Long ? ((Long) r).intValue() : -1;
    }

    // PIN 토큰을 받아 makeCredential(rk=false). 키 터치 필요. credential ID 를 돌려준다
    public byte[] register(int protocol, PinProvider pin) throws IOException {
        PinUvProtocol proto = new PinUvProtocol(protocol);
        byte[] token = getPinToken(proto, pin);
        return makeCredential(proto, token, false, "facesdk");
    }

    // PIN → pinUvAuthToken 을 받아 이 세션에 보관한다. 이후 registerResident / credsMetadata / enumerate / delete 가 쓴다.
    // 틀린 PIN(0x31) 은 PinProvider 로 다시 묻는다 (남은 시도 횟수와 함께). 취소하면 IOException("PIN 입력 취소")
    public void pinToken(int protocol, PinProvider pin) throws IOException {
        PinUvProtocol proto = new PinUvProtocol(protocol);
        byte[] t = getPinToken(proto, pin);
        tokenProto = proto;
        token = t;
    }

    // 저장형(rk=true) credential 1개 = 슬롯 1개. 키 터치 필요.
    // user.id 는 슬롯마다 랜덤 16B : 같은 (rpId, user.id) 면 키가 덮어써 1개만 남는다
    public byte[] registerResident(int index) throws IOException {
        requireToken();
        return makeCredential(tokenProto, token, true, "slot-" + index);
    }

    // 0x41 sub 0x01 getCredsMetadata. pinUvAuthParam = authenticate(token, 0x01)
    public Metadata credsMetadata() throws IOException {
        Map<Object, Object> m = credMgmt("credsMetadata", CM_SUB_GET_CREDS_METADATA, null);
        Metadata md = new Metadata();
        md.existing = m.get(1L) instanceof Long ? ((Long) m.get(1L)).intValue() : -1;
        md.maxRemaining = m.get(2L) instanceof Long ? ((Long) m.get(2L)).intValue() : -1;
        return md;
    }

    // rpId 의 저장형 credential ID 목록. sub 0x04 Begin({1: SHA-256(rpId)}) → sub 0x05 GetNext 를 totalCredentials(0x09) 까지.
    // 0x2E(NO_CREDENTIALS) 는 빈 목록. 터치 없음, 횟수 소모 없음
    public List<byte[]> enumerate(String rpId) throws IOException {
        Map<Object, Object> params = new LinkedHashMap<>();
        try {
            params.put(1, PinUvProtocol.sha256(rpId.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IOException("rpIdHash 계산 실패: " + e);
        }
        List<byte[]> ids = new ArrayList<>();
        Map<Object, Object> first;
        try {
            first = credMgmt("enumerateCredentialsBegin", CM_SUB_ENUMERATE_CREDS_BEGIN, params);
        } catch (CtapException e) {
            if (e.status == 0x2E) return ids;
            throw e;
        }
        int total = first.get(9L) instanceof Long ? ((Long) first.get(9L)).intValue() : 1;
        ids.add(credentialId(first));
        for (int i = 1; i < total; i++) {
            Map<Object, Object> req = new LinkedHashMap<>();
            req.put(1, CM_SUB_ENUMERATE_CREDS_NEXT);
            ids.add(credentialId(call("enumerateCredentialsGetNext", CTAP_CRED_MGMT_PREVIEW, Cbor.encode(req), 5000)));
        }
        return ids;
    }

    // 0x41 sub 0x06 deleteCredential({2: {"id", "type"}}). 터치 없음
    public void delete(byte[] credId) throws IOException {
        Map<Object, Object> desc = new LinkedHashMap<>();
        desc.put("id", credId);
        desc.put("type", "public-key");
        Map<Object, Object> params = new LinkedHashMap<>();
        params.put(2, desc);
        credMgmt("deleteCredential", CM_SUB_DELETE_CREDENTIAL, params);
    }

    // getAssertion(allowList=ids 전부, up=true). 키 터치 필요. 키에 남아 있는 슬롯 중 하나의 credId 를 돌려준다.
    // 목록 중 키에 남은 것이 없으면 0x2E (남은 횟수 없음 또는 다른 키)
    public Assertion assertionAny(List<byte[]> ids) throws IOException {
        List<Object> allow = new ArrayList<>();
        for (byte[] id : ids) {
            Map<Object, Object> desc = new LinkedHashMap<>();
            desc.put("id", id);
            desc.put("type", "public-key");
            allow.add(desc);
        }
        Map<Object, Object> opts = new LinkedHashMap<>();
        opts.put("up", true);

        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, RP_ID);
        req.put(2, clientDataHash());
        req.put(3, allow);
        req.put(5, opts);

        Map<Object, Object> rsp = call("getAssertion", CTAP_GET_ASSERTION, Cbor.encode(req), TOUCH_TIMEOUT_MS);
        Assertion a = new Assertion();
        Object cred = rsp.get(1L);
        if (cred instanceof Map) {
            Object id = ((Map<?, ?>) cred).get("id");
            if (id instanceof byte[]) a.credId = (byte[]) id;
        }
        // allowList 가 1개면 credential(1) 을 생략할 수 있다 (CTAP 2.1 §6.2.2)
        if (a.credId == null && ids.size() == 1) a.credId = ids.get(0);
        if (a.credId == null) throw new IOException("getAssertion 응답에 credential id 없음 (allowList " + ids.size() + "개)");
        Object ad = rsp.get(2L);
        if (ad instanceof byte[] && ((byte[]) ad).length >= 33) a.flags = ((byte[]) ad)[32] & 0xff;
        return a;
    }

    // getAssertion(allowList=credId, up=true). 키 터치 필요. signCount 가 1 오른다
    public Assertion assertion(byte[] credId) throws IOException {
        Map<Object, Object> desc = new LinkedHashMap<>();
        desc.put("id", credId);
        desc.put("type", "public-key");
        List<Object> allow = new ArrayList<>();
        allow.add(desc);
        Map<Object, Object> opts = new LinkedHashMap<>();
        opts.put("up", true);

        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, RP_ID);
        req.put(2, clientDataHash());
        req.put(3, allow);
        req.put(5, opts);

        Map<Object, Object> rsp = call("getAssertion", CTAP_GET_ASSERTION, Cbor.encode(req), TOUCH_TIMEOUT_MS);
        Assertion a = new Assertion();
        // allowList 가 1개면 credential(1) 을 생략할 수 있다 (CTAP 2.1 §6.2.2)
        a.credId = credId;
        Object cred = rsp.get(1L);
        if (cred instanceof Map) {
            Object id = ((Map<?, ?>) cred).get("id");
            if (id instanceof byte[]) a.credId = (byte[]) id;
        }
        // authData = rpIdHash 32 | flags 1 | signCount 4 | ...
        Object ad = rsp.get(2L);
        if (!(ad instanceof byte[]) || ((byte[]) ad).length < 37) throw new IOException("getAssertion authData too short");
        byte[] authData = (byte[]) ad;
        a.flags = authData[32] & 0xff;
        a.signCount = ((authData[33] & 0xffL) << 24) | ((authData[34] & 0xffL) << 16)
                | ((authData[35] & 0xffL) << 8) | (authData[36] & 0xffL);
        return a;
    }

    // ------------------------------------------------------------ private

    private static int pickProtocol(Object list) {
        if (list instanceof List) {
            if (((List<?>) list).contains(2L)) return 2;
            if (((List<?>) list).contains(1L)) return 1;
        }
        return 1;   // CTAP 2.0 키는 목록이 없고 v1 만 지원한다
    }

    private Map<Object, Object> keyAgreement(PinUvProtocol proto) throws IOException {
        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, proto.version);
        req.put(2, PIN_SUB_GET_KEY_AGREEMENT);
        Object peer = call("getKeyAgreement", CTAP_CLIENT_PIN, Cbor.encode(req), 3000).get(1L);
        if (!(peer instanceof Map)) throw new IOException("getKeyAgreement has no keyAgreement");
        try {
            return proto.encapsulate((Map<?, ?>) peer);
        } catch (GeneralSecurityException e) {
            throw new IOException("ECDH 실패: " + e);
        }
    }

    // CTAP 2.0 getPinToken : pinHashEnc = enc(LEFT(SHA-256(PIN), 16)). 틀리면 새 keyAgreement 로 다시 묻는다.
    private byte[] getPinToken(PinUvProtocol proto, PinProvider pin) throws IOException {
        String reason = null;
        while (true) {
            String p = pin.requestPin(pinRetries(proto.version), reason);
            if (p == null) throw new IOException("PIN 입력 취소");
            byte[] pb = p.getBytes(StandardCharsets.UTF_8);
            if (pb.length < 4 || pb.length > 63) {
                reason = "PIN 은 4~63바이트";
                continue;
            }
            Map<Object, Object> platformKey = keyAgreement(proto);
            byte[] pinHashEnc;
            try {
                pinHashEnc = proto.encrypt(Arrays.copyOf(PinUvProtocol.sha256(pb), 16));
            } catch (GeneralSecurityException e) {
                throw new IOException("pinHashEnc 계산 실패: " + e);
            }
            Map<Object, Object> req = new LinkedHashMap<>();
            req.put(1, proto.version);
            req.put(2, PIN_SUB_GET_PIN_TOKEN);
            req.put(3, platformKey);
            req.put(6, pinHashEnc);
            try {
                Object enc = call("getPinToken", CTAP_CLIENT_PIN, Cbor.encode(req), 5000).get(2L);
                if (!(enc instanceof byte[])) throw new IOException("getPinToken has no token");
                return proto.decrypt((byte[]) enc);
            } catch (CtapException e) {
                if (e.status != 0x31) throw e;   // PIN_INVALID 만 다시 묻는다 (0x34 는 키를 다시 꽂아야 함)
                reason = "PIN 이 틀렸습니다";
            } catch (GeneralSecurityException e) {
                throw new IOException("token 복호화 실패: " + e);
            }
        }
    }

    private void requireToken() throws IOException {
        if (token == null) throw new IOException("pinToken() 을 먼저 호출해야 합니다");
    }

    // 0x41 요청 {1: subCommand, 2: params(있으면), 3: pinUvAuthProtocol, 4: authenticate(token, subCommand ‖ cbor(params))}
    private Map<Object, Object> credMgmt(String step, int sub, Map<Object, Object> params) throws IOException {
        requireToken();
        byte[] p = params == null ? new byte[0] : Cbor.encode(params);
        byte[] msg = new byte[1 + p.length];
        msg[0] = (byte) sub;
        System.arraycopy(p, 0, msg, 1, p.length);
        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, sub);
        if (params != null) req.put(2, params);
        req.put(3, tokenProto.version);
        try {
            req.put(4, tokenProto.authenticate(token, msg));
        } catch (GeneralSecurityException e) {
            throw new IOException("pinUvAuthParam 계산 실패: " + e);
        }
        return call(step, CTAP_CRED_MGMT_PREVIEW, Cbor.encode(req), 5000);
    }

    // enumerateCredentials 응답 0x07 credentialID = PublicKeyCredentialDescriptor {"id", "type"}
    private static byte[] credentialId(Map<Object, Object> rsp) throws IOException {
        Object d = rsp.get(7L);
        Object id = d instanceof Map ? ((Map<?, ?>) d).get("id") : null;
        if (!(id instanceof byte[])) throw new IOException("enumerateCredentials 응답에 credentialID 없음");
        return (byte[]) id;
    }

    private byte[] makeCredential(PinUvProtocol proto, byte[] token, boolean rk, String userName) throws IOException {
        byte[] userId = new byte[16];
        new SecureRandom().nextBytes(userId);

        Map<Object, Object> rp = new LinkedHashMap<>();
        rp.put("id", RP_ID);
        rp.put("name", "Alchera FaceSDK");
        Map<Object, Object> user = new LinkedHashMap<>();
        user.put("id", userId);
        user.put("name", userName);
        user.put("displayName", userName);
        Map<Object, Object> es256 = new LinkedHashMap<>();
        es256.put("alg", -7);
        es256.put("type", "public-key");
        List<Object> params = new ArrayList<>();
        params.add(es256);
        Map<Object, Object> opts = new LinkedHashMap<>();
        opts.put("rk", rk);

        byte[] cdh = clientDataHash();
        Map<Object, Object> req = new LinkedHashMap<>();
        req.put(1, cdh);
        req.put(2, rp);
        req.put(3, user);
        req.put(4, params);
        req.put(7, opts);
        try {
            req.put(8, proto.authenticate(token, cdh));   // pinUvAuthParam
        } catch (GeneralSecurityException e) {
            throw new IOException("pinUvAuthParam 계산 실패: " + e);
        }
        req.put(9, proto.version);                        // pinUvAuthProtocol

        Map<Object, Object> rsp = call("makeCredential", CTAP_MAKE_CREDENTIAL, Cbor.encode(req), TOUCH_TIMEOUT_MS);
        byte[] authData = (byte[]) rsp.get(2L);
        // authData = rpIdHash 32 | flags 1 | signCount 4 | aaguid 16 | credIdLen 2 | credId | pubkey
        if (authData == null || authData.length < 55 || (authData[32] & 0x40) == 0) {
            throw new IOException("makeCredential authData has no attested credential data");
        }
        int len = ((authData[53] & 0xff) << 8) | (authData[54] & 0xff);
        if (55 + len > authData.length) throw new IOException("makeCredential credIdLen out of range: " + len);
        return Arrays.copyOfRange(authData, 55, 55 + len);
    }

    @SuppressWarnings("unchecked")
    private Map<Object, Object> call(String step, int cmd, byte[] payload, int timeoutMs) throws IOException {
        byte[] r = hid.cbor(cmd, payload, timeoutMs);
        if (r.length == 0) throw new IOException(step + " empty response");
        int status = r[0] & 0xff;
        if (status != 0) throw new CtapException(step, status);
        if (r.length == 1) return new LinkedHashMap<>();
        return (Map<Object, Object>) Cbor.decode(r, 1, r.length - 1);
    }

    private static byte[] clientDataHash() {
        byte[] h = new byte[32];
        new SecureRandom().nextBytes(h);
        return h;
    }

    public static String b64url(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    public static byte[] fromB64url(String s) {
        return Base64.decode(s, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    public static String statusName(int s) {
        switch (s) {
            case 0x00: return "OK";
            case 0x01: return "INVALID_COMMAND";
            case 0x02: return "INVALID_PARAMETER";
            case 0x11: return "CBOR_UNEXPECTED_TYPE";
            case 0x12: return "INVALID_CBOR";
            case 0x14: return "MISSING_PARAMETER";
            case 0x15: return "LIMIT_EXCEEDED";
            case 0x19: return "CREDENTIAL_EXCLUDED";
            case 0x22: return "INVALID_CREDENTIAL";
            case 0x27: return "OPERATION_DENIED";
            case 0x28: return "KEY_STORE_FULL";
            case 0x2B: return "UNSUPPORTED_OPTION";
            case 0x2C: return "INVALID_OPTION";
            case 0x2D: return "KEEPALIVE_CANCEL";
            case 0x2E: return "NO_CREDENTIALS";
            case 0x2F: return "USER_ACTION_TIMEOUT";
            case 0x30: return "NOT_ALLOWED";
            case 0x31: return "PIN_INVALID";
            case 0x32: return "PIN_BLOCKED";
            case 0x33: return "PIN_AUTH_INVALID";
            case 0x34: return "PIN_AUTH_BLOCKED";
            case 0x35: return "PIN_NOT_SET";
            case 0x36: return "PUAT_REQUIRED(PIN_REQUIRED)";
            case 0x37: return "PIN_POLICY_VIOLATION";
            case 0x3D: return "INVALID_SUBCOMMAND";
            case 0x40: return "UNAUTHORIZED_PERMISSION";
            default: return "?";
        }
    }
}
