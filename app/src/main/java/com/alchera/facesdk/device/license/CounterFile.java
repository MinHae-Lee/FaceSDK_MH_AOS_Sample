package com.alchera.facesdk.device.license;

import com.alcherainc.license.Activator;
import com.alcherainc.license.ActivatorBool;
import com.alcherainc.license.ActivatorString;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

//
// 1파일 쓰기·읽기 = LicenseActivator.jar 의 native (plan D26, 슬롯 모델 S2 / 정할 것 1ⓐ).
//   IssueCounterFile(String licensePath, String outPath, byte[] packed, long N, long 0) → ActivatorBool
//   ReadCounterFile(String licensePath, String path)                                    → ActivatorString "packed(hex);N;0;LIC_NUM"
//   packed = [L(2B big-endian) | credId] × N, N 1~256 (JNI 시그니처는 그대로, credId 인자에 슬롯 목록을 묶어 넘긴다)
// case3/out 의 jar 를 쓰므로 직접 호출한다 (시그니처가 바뀌면 컴파일에서 잡힌다).
//
final class CounterFile {

    static final int MAX_SLOTS = 256;

    static final class Content {
        List<byte[]> credIds;
        long n;
        String licNum;
    }

    private CounterFile() {}

    static ActivatorBool issue(Activator act, String licensePath, String outPath, List<byte[]> credIds) {
        return act.IssueCounterFile(licensePath, outPath, pack(credIds), credIds.size(), 0);
    }

    static Content read(Activator act, String licensePath, String path) {
        ActivatorString s = act.ReadCounterFile(licensePath, path);
        if (s == null || !s.result || s.string == null) {
            throw new IllegalStateException("ReadCounterFile 실패 err=" + (s == null ? "null" : s.last_error));
        }
        String[] f = s.string.split(";", -1);
        if (f.length < 4) throw new IllegalStateException("ReadCounterFile 형식 오류: " + s.string);
        Content c = new Content();
        c.n = Long.parseLong(f[1]);
        c.credIds = unpack(hex(f[0]));
        if (c.credIds.size() != c.n) throw new IllegalStateException("슬롯 수 불일치: N=" + c.n + " 목록=" + c.credIds.size());
        c.licNum = f[3];
        return c;
    }

    static byte[] pack(List<byte[]> credIds) {
        if (credIds.isEmpty() || credIds.size() > MAX_SLOTS) throw new IllegalArgumentException("슬롯 수 1~" + MAX_SLOTS + ": " + credIds.size());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] id : credIds) {
            if (id.length == 0 || id.length > 0xffff) throw new IllegalArgumentException("credId 길이 오류: " + id.length);
            out.write(id.length >> 8);
            out.write(id.length);
            out.write(id, 0, id.length);
        }
        return out.toByteArray();
    }

    static List<byte[]> unpack(byte[] b) {
        List<byte[]> ids = new ArrayList<>();
        int p = 0;
        while (p < b.length) {
            if (p + 2 > b.length) throw new IllegalStateException("슬롯 목록 길이 필드 잘림 at " + p);
            int len = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            p += 2;
            if (len == 0 || p + len > b.length) throw new IllegalStateException("슬롯 목록 L 오류: " + len + " at " + (p - 2));
            byte[] id = new byte[len];
            System.arraycopy(b, p, id, 0, len);
            ids.add(id);
            p += len;
        }
        return ids;
    }

    // 목록에 같은 credId 가 있는지 (byte 비교)
    static boolean contains(List<byte[]> ids, byte[] id) {
        for (byte[] x : ids) if (java.util.Arrays.equals(x, id)) return true;
        return false;
    }

    // a 중 b 에도 있는 것 (a 순서 유지)
    static List<byte[]> intersect(List<byte[]> a, List<byte[]> b) {
        List<byte[]> r = new ArrayList<>();
        for (byte[] x : a) if (contains(b, x)) r.add(x);
        return r;
    }

    private static byte[] hex(String h) {
        if (h.length() % 2 != 0) throw new IllegalStateException("credId hex 길이 오류: " + h.length());
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
