package dev.goreclient.port1710.party;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Small text-only WebSocket client (RFC 6455) for Java 8. One reader thread; writes may come from another. */
final class PartySocket implements Closeable {
    private static final int LARGEST = 32768;
    static final class Refused extends IOException {
        final int code;
        Refused(int code) { super("Party service refused: " + code); this.code = code; }
    }
    /** The server closed the connection and said why. */
    static final class Closed extends IOException {
        final int code;
        Closed(int code) { super("Party connection closed: " + code); this.code = code; }
    }

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final SecureRandom random = new SecureRandom();

    /** Encrypted addresses only. Plain ws:// is accepted for this PC alone, for the local test service. */
    static boolean allowed(URI uri) {
        String host = uri.getHost();
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null) return false;
        return "wss".equals(uri.getScheme()) || "ws".equals(uri.getScheme()) && "127.0.0.1".equals(host);
    }

    PartySocket(URI uri, String pass, int quiet) throws IOException { this(uri, pass, quiet, ""); }
    /** More headers, each with its line end. */
    PartySocket(URI uri, String pass, int quiet, String more) throws IOException {
        if (!allowed(uri)) throw new IOException("Party address not allowed");
        boolean secure = "wss".equals(uri.getScheme());
        int port = uri.getPort() > 0 ? uri.getPort() : secure ? 443 : 80;
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(uri.getHost(), port), 5000);
            raw.setSoTimeout(8000);
            raw.setTcpNoDelay(true);
            if (secure) {
                SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, uri.getHost(), port, true);
                raw = tls;
                SSLParameters check = tls.getSSLParameters();
                check.setEndpointIdentificationAlgorithm("HTTPS"); // plain sockets do not check the host name by themselves
                tls.setSSLParameters(check);
                tls.startHandshake();
            }
            in = new BufferedInputStream(raw.getInputStream());
            out = raw.getOutputStream();
            byte[] nonce = new byte[16];
            random.nextBytes(nonce);
            String key = Base64.getEncoder().encodeToString(nonce);
            out.write(("GET " + uri.getRawPath() + " HTTP/1.1\r\nHost: " + uri.getHost() + (uri.getPort() > 0 ? ":" + port : "")
                + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: " + key
                + "\r\nUser-Agent: GoreClient (Java; party)\r\nX-Gore-Party: " + pass + "\r\n" + more + "\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String[] status = line().split(" ", 3);
            if (status.length < 2 || !status[1].matches("[0-9]{3}")) throw new IOException("Not a web service");
            String accept = null;
            for (int i = 0; ; i++) {
                String header = line();
                if (header.isEmpty()) break;
                if (i > 60) throw new IOException("Too many headers");
                int colon = header.indexOf(':');
                if (colon > 0 && header.substring(0, colon).toLowerCase(Locale.ROOT).equals("sec-websocket-accept")) accept = header.substring(colon + 1).trim();
            }
            if (!"101".equals(status[1])) throw new Refused(Integer.parseInt(status[1]));
            if (!accept(key).equals(accept)) throw new IOException("Wrong handshake answer");
            raw.setSoTimeout(quiet);
            socket = raw;
        } catch (IOException | RuntimeException failure) {
            try { raw.close(); } catch (IOException ignored) { }
            throw failure;
        }
    }

    static String accept(String key) throws IOException {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
    }

    private String line() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new EOFException();
            if (text.length() > 4096) throw new IOException("Header too long");
            if (c != '\r') text.append((char) c);
        }
        return text.toString();
    }

    private int octet() throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException();
        return b;
    }

    /** The next text message, or null when nothing arrived within the quiet time. */
    String read() throws IOException {
        ByteArrayOutputStream whole = null;
        for (;;) {
            int first;
            try { first = octet(); }
            catch (SocketTimeoutException quiet) { if (whole == null) return null; throw quiet; }
            int second = octet(), op = first & 15;
            if ((second & 128) != 0 || (first & 112) != 0) throw new IOException("Bad frame");
            long size = second & 127;
            if (size == 126) size = octet() << 8 | octet();
            else if (size == 127) throw new IOException("Frame too large");
            if (size + (whole == null ? 0 : whole.size()) > LARGEST) throw new IOException("Message too large");
            byte[] data = new byte[(int) size];
            for (int at = 0; at < data.length; ) {
                int n = in.read(data, at, data.length - at);
                if (n < 0) throw new EOFException();
                at += n;
            }
            switch (op) {
                case 8: throw new Closed(data.length < 2 ? 1005 : (data[0] & 255) << 8 | data[1] & 255);
                case 9: write(10, data); continue;
                case 10: continue;
                case 0: if (whole == null) throw new IOException("Bad frame"); break;
                case 1: if (whole != null) throw new IOException("Bad frame"); whole = new ByteArrayOutputStream(); break;
                default: throw new IOException("Unexpected frame");
            }
            whole.write(data);
            if ((first & 128) != 0) return new String(whole.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    void send(String text) throws IOException { write(1, text.getBytes(StandardCharsets.UTF_8)); }

    private synchronized void write(int op, byte[] data) throws IOException {
        if (data.length > 65535) throw new IOException("Message too large");
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        int head = data.length < 126 ? 2 : 4;
        byte[] frame = new byte[head + 4 + data.length];
        frame[0] = (byte) (128 | op);
        if (head == 2) frame[1] = (byte) (128 | data.length);
        else { frame[1] = (byte) (128 | 126); frame[2] = (byte) (data.length >>> 8); frame[3] = (byte) data.length; }
        System.arraycopy(mask, 0, frame, head, 4);
        for (int i = 0; i < data.length; i++) frame[head + 4 + i] = (byte) (data[i] ^ mask[i & 3]);
        out.write(frame);
        out.flush();
    }

    @Override public void close() {
        try { write(8, new byte[]{3, (byte) 232}); } catch (IOException ignored) { }
        abort();
    }
    void abort() { try { socket.close(); } catch (IOException ignored) { } }
}
