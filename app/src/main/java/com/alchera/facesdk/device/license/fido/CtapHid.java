package com.alchera.facesdk.device.license.fido;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Arrays;

//
// CTAPHID (FIDO CTAP 2.1 §11.2) over Android USB host.
// - 초기 패킷 : CID 4 | CMD 1 (bit7=1) | BCNT 2 | DATA (report-7)
// - 연속 패킷 : CID 4 | SEQ 1 (0..0x7f)       | DATA (report-5)
// - 네트워크/Play services 를 쓰지 않는다.
//
public final class CtapHid implements AutoCloseable {

    public static final int CMD_INIT = 0x86;
    public static final int CMD_CBOR = 0x90;
    public static final int CMD_CANCEL = 0x91;
    public static final int CMD_KEEPALIVE = 0xBB;
    public static final int CMD_ERROR = 0xBF;

    private static final int BROADCAST_CID = 0xffffffff;
    private static final int IO_TIMEOUT_MS = 1000;

    private final UsbDeviceConnection conn;
    private final UsbInterface iface;
    private final UsbEndpoint epIn;
    private final UsbEndpoint epOut;
    private final int reportSize;
    private int cid = BROADCAST_CID;

    // 첫 번째 HID 인터페이스(class 3)에 interrupt IN/OUT 1쌍이 있으면 그 인터페이스를 쓴다
    public static UsbInterface findHidInterface(UsbDevice dev) {
        for (int i = 0; i < dev.getInterfaceCount(); i++) {
            UsbInterface itf = dev.getInterface(i);
            if (itf.getInterfaceClass() != UsbConstants.USB_CLASS_HID) continue;
            boolean in = false, out = false;
            for (int e = 0; e < itf.getEndpointCount(); e++) {
                UsbEndpoint ep = itf.getEndpoint(e);
                if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_INT) continue;
                if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = true;
                else out = true;
            }
            if (in && out) return itf;
        }
        return null;
    }

    public CtapHid(UsbManager mgr, UsbDevice dev) throws IOException {
        iface = findHidInterface(dev);
        if (iface == null) throw new IOException("no HID interface with interrupt IN/OUT");

        UsbEndpoint in = null, out = null;
        for (int e = 0; e < iface.getEndpointCount(); e++) {
            UsbEndpoint ep = iface.getEndpoint(e);
            if (ep.getType() != UsbConstants.USB_ENDPOINT_XFER_INT) continue;
            if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
            else out = ep;
        }
        epIn = in;
        epOut = out;
        reportSize = epOut.getMaxPacketSize();

        conn = mgr.openDevice(dev);
        if (conn == null) throw new IOException("openDevice failed (permission?)");
        if (!conn.claimInterface(iface, true)) {
            conn.close();
            throw new IOException("claimInterface failed (if=" + iface.getId() + ")");
        }
    }

    public int interfaceId() { return iface.getId(); }

    public int reportSize() { return reportSize; }

    // CTAPHID_INIT : broadcast CID 로 nonce 를 보내고 채널 CID 를 받는다
    public void init() throws IOException {
        byte[] nonce = new byte[8];
        new SecureRandom().nextBytes(nonce);
        cid = BROADCAST_CID;
        long deadline = System.currentTimeMillis() + 3000;
        send(CMD_INIT, nonce);
        while (true) {
            Response r = receive(deadline);
            if (r.cmd == CMD_INIT && r.data.length >= 12
                    && Arrays.equals(Arrays.copyOfRange(r.data, 0, 8), nonce)) {
                cid = ((r.data[8] & 0xff) << 24) | ((r.data[9] & 0xff) << 16)
                        | ((r.data[10] & 0xff) << 8) | (r.data[11] & 0xff);
                return;
            }
        }
    }

    // CTAPHID_CBOR : [ctap 명령 1B | cbor payload] → [status 1B | cbor 응답]
    public byte[] cbor(int ctapCmd, byte[] payload, int timeoutMs) throws IOException {
        byte[] req = new byte[1 + (payload == null ? 0 : payload.length)];
        req[0] = (byte) ctapCmd;
        if (payload != null) System.arraycopy(payload, 0, req, 1, payload.length);

        long deadline = System.currentTimeMillis() + timeoutMs;
        send(CMD_CBOR, req);
        while (true) {
            Response r = receive(deadline);
            if (r.cmd == CMD_KEEPALIVE) continue;   // 사용자 터치 대기
            if (r.cmd == CMD_ERROR) {
                throw new IOException("CTAPHID_ERROR 0x" + String.format("%02x", r.data.length > 0 ? r.data[0] & 0xff : 0));
            }
            if (r.cmd == CMD_CBOR) return r.data;
        }
    }

    private void send(int cmd, byte[] data) throws IOException {
        int off = 0;
        int seq = 0;
        byte[] pkt = new byte[reportSize];
        // 초기 패킷
        putCid(pkt);
        pkt[4] = (byte) cmd;
        pkt[5] = (byte) (data.length >> 8);
        pkt[6] = (byte) data.length;
        int n = Math.min(data.length, reportSize - 7);
        System.arraycopy(data, 0, pkt, 7, n);
        write(pkt);
        off += n;
        // 연속 패킷
        while (off < data.length) {
            Arrays.fill(pkt, (byte) 0);
            putCid(pkt);
            pkt[4] = (byte) (seq++ & 0x7f);
            n = Math.min(data.length - off, reportSize - 5);
            System.arraycopy(data, off, pkt, 5, n);
            write(pkt);
            off += n;
        }
    }

    private static final class Response {
        int cmd;
        byte[] data;
    }

    private Response receive(long deadline) throws IOException {
        byte[] pkt = new byte[reportSize];
        // 초기 패킷(우리 CID, bit7=1) 이 올 때까지 읽는다
        while (true) {
            read(pkt, deadline);
            if (getCid(pkt) != cid) continue;
            if ((pkt[4] & 0x80) == 0) continue;
            break;
        }
        Response r = new Response();
        r.cmd = pkt[4] & 0xff;
        int total = ((pkt[5] & 0xff) << 8) | (pkt[6] & 0xff);
        ByteArrayOutputStream buf = new ByteArrayOutputStream(total);
        buf.write(pkt, 7, Math.min(total, reportSize - 7));
        int expectSeq = 0;
        while (buf.size() < total) {
            read(pkt, deadline);
            if (getCid(pkt) != cid) continue;
            if ((pkt[4] & 0xff) != expectSeq) throw new IOException("CTAPHID seq mismatch");
            expectSeq++;
            buf.write(pkt, 5, Math.min(total - buf.size(), reportSize - 5));
        }
        r.data = buf.toByteArray();
        return r;
    }

    private void write(byte[] pkt) throws IOException {
        int n = conn.bulkTransfer(epOut, pkt, pkt.length, IO_TIMEOUT_MS);
        if (n != pkt.length) throw new IOException("USB write failed: " + n);
    }

    private void read(byte[] pkt, long deadline) throws IOException {
        while (true) {
            if (System.currentTimeMillis() > deadline) throw new IOException("CTAPHID timeout");
            int n = conn.bulkTransfer(epIn, pkt, pkt.length, IO_TIMEOUT_MS);
            if (n == pkt.length) return;
            if (n > 0) throw new IOException("USB short read: " + n);
            // n < 0 : 이번 1초 안에 데이터 없음 → deadline 까지 다시 읽는다
        }
    }

    private void putCid(byte[] pkt) {
        pkt[0] = (byte) (cid >> 24);
        pkt[1] = (byte) (cid >> 16);
        pkt[2] = (byte) (cid >> 8);
        pkt[3] = (byte) cid;
    }

    private static int getCid(byte[] pkt) {
        return ((pkt[0] & 0xff) << 24) | ((pkt[1] & 0xff) << 16) | ((pkt[2] & 0xff) << 8) | (pkt[3] & 0xff);
    }

    @Override
    public void close() {
        conn.releaseInterface(iface);
        conn.close();
    }
}
