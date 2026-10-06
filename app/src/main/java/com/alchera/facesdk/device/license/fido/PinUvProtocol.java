package com.alchera.facesdk.device.license.fido;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

//
// PIN/UV Auth Protocol 1·2 (FIDO CTAP 2.1 §6.5.6, §6.5.7) - 플랫폼 쪽.
// - encapsulate : 인증기 COSE 공개키 → (플랫폼 COSE 공개키, 공유 비밀)
// - decrypt     : 인증기가 암호화해 보낸 pinUvAuthToken 복호화
// - authenticate: pinUvAuthParam = HMAC-SHA256(token, clientDataHash) (v1 은 앞 16B)
// - android 의존성 없음 (빌드 PC 에서 javac 로 단독 검증 가능)
//
public final class PinUvProtocol {

    public final int version;          // 1 또는 2
    private byte[] hmacKey;            // v1: SHA-256(Z), v2: HKDF(Z, "CTAP2 HMAC key")
    private byte[] aesKey;             // v1: SHA-256(Z), v2: HKDF(Z, "CTAP2 AES key")

    public PinUvProtocol(int version) {
        if (version != 1 && version != 2) throw new IllegalArgumentException("pinUvAuthProtocol " + version);
        this.version = version;
    }

    // 인증기 keyAgreement(COSE_Key) 를 받아 ECDH 후 공유 비밀을 만들고, 보낼 플랫폼 COSE_Key 를 돌려준다
    public Map<Object, Object> encapsulate(Map<?, ?> peerCose) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        KeyPair kp = g.generateKeyPair();
        ECPublicKey mine = (ECPublicKey) kp.getPublic();

        byte[] px = (byte[]) peerCose.get(-2L);
        byte[] py = (byte[]) peerCose.get(-3L);
        if (px == null || py == null) throw new GeneralSecurityException("keyAgreement has no x/y");
        ECPoint w = new ECPoint(new BigInteger(1, px), new BigInteger(1, py));
        ECPublicKey peer = (ECPublicKey) KeyFactory.getInstance("EC")
                .generatePublic(new ECPublicKeySpec(w, mine.getParams()));

        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(kp.getPrivate());
        ka.doPhase(peer, true);
        byte[] z = fixed32(ka.generateSecret());   // 공유점의 x 좌표

        if (version == 1) {
            byte[] k = sha256(z);
            hmacKey = k;
            aesKey = k;
        } else {
            byte[] salt = new byte[32];
            hmacKey = hkdf32(salt, z, "CTAP2 HMAC key");
            aesKey = hkdf32(salt, z, "CTAP2 AES key");
        }
        return cose(mine);
    }

    public byte[] encrypt(byte[] plain) throws GeneralSecurityException {
        byte[] iv = new byte[16];
        if (version == 2) new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(iv));
        byte[] ct = c.doFinal(plain);
        if (version == 1) return ct;
        byte[] out = new byte[16 + ct.length];
        System.arraycopy(iv, 0, out, 0, 16);
        System.arraycopy(ct, 0, out, 16, ct.length);
        return out;
    }

    public byte[] decrypt(byte[] data) throws GeneralSecurityException {
        byte[] iv = new byte[16];
        byte[] ct = data;
        if (version == 2) {
            if (data.length < 16) throw new GeneralSecurityException("ciphertext too short");
            iv = Arrays.copyOfRange(data, 0, 16);
            ct = Arrays.copyOfRange(data, 16, data.length);
        }
        Cipher c = Cipher.getInstance("AES/CBC/NoPadding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(iv));
        return c.doFinal(ct);
    }

    // pinUvAuthParam 계산. key = pinUvAuthToken
    public byte[] authenticate(byte[] key, byte[] msg) throws GeneralSecurityException {
        byte[] h = hmac(key, msg);
        return version == 1 ? Arrays.copyOf(h, 16) : h;
    }

    // 공유 비밀로 만든 HMAC 키 (검증용)
    byte[] sharedHmacKey() { return hmacKey; }

    // ------------------------------------------------------------ util

    static Map<Object, Object> cose(ECPublicKey k) {
        Map<Object, Object> m = new LinkedHashMap<>();
        m.put(1, 2);      // kty  : EC2
        m.put(3, -25);    // alg  : ECDH-ES+HKDF-256 (명세 고정값)
        m.put(-1, 1);     // crv  : P-256
        m.put(-2, fixed32(k.getW().getAffineX().toByteArray()));
        m.put(-3, fixed32(k.getW().getAffineY().toByteArray()));
        return m;
    }

    static byte[] fixed32(byte[] b) {
        if (b.length == 32) return b;
        byte[] r = new byte[32];
        if (b.length > 32) System.arraycopy(b, b.length - 32, r, 0, 32);   // 부호 바이트 제거
        else System.arraycopy(b, 0, r, 32 - b.length, b.length);            // 앞자리 0 채움
        return r;
    }

    static byte[] sha256(byte[] b) throws GeneralSecurityException {
        return java.security.MessageDigest.getInstance("SHA-256").digest(b);
    }

    static byte[] hmac(byte[] key, byte[] msg) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(msg);
    }

    // RFC 5869 HKDF-SHA256, 출력 32B (1블록)
    static byte[] hkdf32(byte[] salt, byte[] ikm, String info) throws GeneralSecurityException {
        byte[] prk = hmac(salt, ikm);
        byte[] in = info.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] t = Arrays.copyOf(in, in.length + 1);
        t[in.length] = 1;
        return hmac(prk, t);
    }
}
