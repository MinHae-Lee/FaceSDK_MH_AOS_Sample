package com.alchera.facesdk.device.license.fido;

import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

//
// CTAP2 에 필요한 만큼만 구현한 CBOR (RFC 8949).
// - 인코드 : Integer/Long, byte[], String, Boolean, List, Map
// - map 키는 CTAP2 canonical 순서(인코딩 길이 → 바이트 사전순)로 정렬한다.
// - 디코드 : Long, byte[], String, Boolean, null, List<Object>, Map<Object,Object> (tag 는 건너뛴다)
// - android 의존성 없음 (빌드 PC 에서 javac 로 단독 검증 가능)
//
public final class Cbor {

    private Cbor() {}

    // ------------------------------------------------------------ encode

    public static byte[] encode(Object v) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, v);
        return out.toByteArray();
    }

    private static void writeHead(ByteArrayOutputStream out, int major, long n) {
        int mt = major << 5;
        if (n < 24) {
            out.write(mt | (int) n);
        } else if (n < 0x100) {
            out.write(mt | 24);
            out.write((int) n);
        } else if (n < 0x10000) {
            out.write(mt | 25);
            out.write((int) (n >> 8));
            out.write((int) n);
        } else if (n < 0x100000000L) {
            out.write(mt | 26);
            for (int s = 24; s >= 0; s -= 8) out.write((int) (n >> s));
        } else {
            out.write(mt | 27);
            for (int s = 56; s >= 0; s -= 8) out.write((int) (n >> s));
        }
    }

    @SuppressWarnings("unchecked")
    private static void write(ByteArrayOutputStream out, Object v) {
        if (v instanceof Integer || v instanceof Long) {
            long n = ((Number) v).longValue();
            if (n >= 0) writeHead(out, 0, n);
            else writeHead(out, 1, -1 - n);
        } else if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            writeHead(out, 2, b.length);
            out.write(b, 0, b.length);
        } else if (v instanceof String) {
            byte[] b = ((String) v).getBytes(StandardCharsets.UTF_8);
            writeHead(out, 3, b.length);
            out.write(b, 0, b.length);
        } else if (v instanceof List) {
            List<Object> l = (List<Object>) v;
            writeHead(out, 4, l.size());
            for (Object o : l) write(out, o);
        } else if (v instanceof Map) {
            Map<Object, Object> m = (Map<Object, Object>) v;
            List<byte[][]> entries = new ArrayList<>();
            for (Map.Entry<Object, Object> e : m.entrySet()) {
                entries.add(new byte[][]{encode(e.getKey()), encode(e.getValue())});
            }
            // MH Sample(minSdk 21) 이식 시 추가한 분기. List.sort 는 API 24+ 라서 그 아래는 Collections.sort 로 같은 정렬을 한다.
            // API 24+ 는 COUNTER 패키지 원본(실기 검증) 줄을 그대로 탄다.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                entries.sort((a, b) -> compareCanonical(a[0], b[0]));
            } else {
                Collections.sort(entries, (a, b) -> compareCanonical(a[0], b[0]));
            }
            writeHead(out, 5, entries.size());
            for (byte[][] e : entries) {
                out.write(e[0], 0, e[0].length);
                out.write(e[1], 0, e[1].length);
            }
        } else if (v instanceof Boolean) {
            out.write(((Boolean) v) ? 0xf5 : 0xf4);
        } else if (v == null) {
            out.write(0xf6);
        } else {
            throw new IllegalArgumentException("unsupported CBOR type: " + v.getClass());
        }
    }

    private static int compareCanonical(byte[] a, byte[] b) {
        if (a.length != b.length) return a.length - b.length;
        for (int i = 0; i < a.length; i++) {
            int d = (a[i] & 0xff) - (b[i] & 0xff);
            if (d != 0) return d;
        }
        return 0;
    }

    // ------------------------------------------------------------ decode

    public static Object decode(byte[] b) {
        return decode(b, 0, b.length);
    }

    public static Object decode(byte[] b, int off, int len) {
        Reader r = new Reader(b, off, off + len);
        return r.read();
    }

    private static final class Reader {
        final byte[] b;
        int p;
        final int end;

        Reader(byte[] b, int off, int end) {
            this.b = b;
            this.p = off;
            this.end = end;
        }

        int u8() {
            if (p >= end) throw new IllegalArgumentException("CBOR truncated at " + p);
            return b[p++] & 0xff;
        }

        long arg(int info) {
            if (info < 24) return info;
            int n;
            switch (info) {
                case 24: n = 1; break;
                case 25: n = 2; break;
                case 26: n = 4; break;
                case 27: n = 8; break;
                default: throw new IllegalArgumentException("CBOR indefinite/reserved length: " + info);
            }
            long v = 0;
            for (int i = 0; i < n; i++) v = (v << 8) | u8();
            return v;
        }

        byte[] bytes(long n) {
            if (n < 0 || p + n > end) throw new IllegalArgumentException("CBOR length out of range: " + n);
            byte[] r = Arrays.copyOfRange(b, p, p + (int) n);
            p += (int) n;
            return r;
        }

        Object read() {
            int ib = u8();
            int major = ib >> 5;
            int info = ib & 0x1f;
            switch (major) {
                case 0: return arg(info);
                case 1: return -1 - arg(info);
                case 2: return bytes(arg(info));
                case 3: return new String(bytes(arg(info)), StandardCharsets.UTF_8);
                case 4: {
                    long n = arg(info);
                    List<Object> l = new ArrayList<>();
                    for (long i = 0; i < n; i++) l.add(read());
                    return l;
                }
                case 5: {
                    long n = arg(info);
                    Map<Object, Object> m = new LinkedHashMap<>();
                    for (long i = 0; i < n; i++) {
                        Object k = read();
                        m.put(k, read());
                    }
                    return m;
                }
                case 6:
                    arg(info);
                    return read();
                default:
                    if (info == 20) return Boolean.FALSE;
                    if (info == 21) return Boolean.TRUE;
                    if (info == 22 || info == 23) return null;
                    throw new IllegalArgumentException("CBOR simple/float not supported: 0x" + Integer.toHexString(ib));
            }
        }
    }

    // ------------------------------------------------------------ util

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    // 로그용 : byte[] 를 hex 로 보여 준다
    @SuppressWarnings("unchecked")
    public static String toDebugString(Object v) {
        if (v instanceof byte[]) return "h'" + hex((byte[]) v) + "'";
        if (v instanceof String) return "\"" + v + "\"";
        if (v instanceof List) {
            StringBuilder sb = new StringBuilder("[");
            for (Object o : (List<Object>) v) {
                if (sb.length() > 1) sb.append(", ");
                sb.append(toDebugString(o));
            }
            return sb.append("]").toString();
        }
        if (v instanceof Map) {
            StringBuilder sb = new StringBuilder("{");
            for (Map.Entry<Object, Object> e : ((Map<Object, Object>) v).entrySet()) {
                if (sb.length() > 1) sb.append(", ");
                sb.append(toDebugString(e.getKey())).append(": ").append(toDebugString(e.getValue()));
            }
            return sb.append("}").toString();
        }
        return String.valueOf(v);
    }
}
