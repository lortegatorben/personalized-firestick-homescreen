package io.github.lortegatorben.firetvhome;

import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Yahoo's live price stream: a WebSocket that sends each new price as a small protobuf message. */
final class StockStream {
    interface Listener {
        /** Called on the stream's own thread. */
        void onPrice(String symbol, double price);
    }

    private static final String TAG = "FireTvHome";
    private static final String HOST = "streamer.finance.yahoo.com";
    private static final int QUIET_MS = 60 * 1000;
    private static final int MAX_FRAME = 1 << 20;
    private static final int REGULAR_HOURS = 1;

    private final String[] symbols;
    private final Listener listener;
    private final SecureRandom random = new SecureRandom();
    private volatile boolean stopped;
    private volatile SSLSocket socket;

    StockStream(String[] symbols, Listener listener) {
        this.symbols = symbols;
        this.listener = listener;
    }

    void start() {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                stayConnected();
            }
        }, "StockStream");
        thread.setDaemon(true);
        thread.start();
    }

    /** Closing writes to the network, which isn't allowed on the main thread. */
    void stop() {
        stopped = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                closeSocket();
            }
        }, "StockStreamClose").start();
    }

    private void closeSocket() {
        SSLSocket open = socket;
        if (open != null) {
            try {
                open.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void stayConnected() {
        int failures = 0;
        while (!stopped) {
            long started = System.nanoTime();
            try {
                connectAndRead();
            } catch (Exception e) {
                if (!stopped) {
                    Log.w(TAG, "Live prices interrupted: " + e);
                }
            } finally {
                closeSocket();
            }
            boolean lasted = System.nanoTime() - started > 60_000_000_000L;
            failures = lasted ? 0 : failures + 1;
            long wait = StockPrices.retryDelay(failures, 60 * 1000L);
            for (long slept = 0; slept < wait && !stopped; slept += 500) {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
    }

    private void connectAndRead() throws Exception {
        SSLSocket s = (SSLSocket) SSLSocketFactory.getDefault().createSocket(HOST, 443);
        socket = s;
        if (stopped) {
            return;
        }
        s.setSoTimeout(QUIET_MS);
        s.startHandshake();
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(HOST, s.getSession())) {
            throw new IOException("Unexpected certificate for " + HOST);
        }
        DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        OutputStream out = s.getOutputStream();
        openWebSocket(in, out);
        send(out, 1, new JSONObject().put("subscribe", new JSONArray(symbols)).toString()
                .getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream message = new ByteArrayOutputStream();
        while (!stopped) {
            int first = in.readUnsignedByte();
            int second = in.readUnsignedByte();
            long length = second & 127;
            if (length == 126) {
                length = in.readUnsignedShort();
            } else if (length == 127) {
                length = in.readLong();
            }
            if ((second & 128) != 0 || length < 0 || length > MAX_FRAME) {
                throw new IOException("Unexpected frame");
            }
            byte[] data = new byte[(int) length];
            in.readFully(data);
            int kind = first & 15;
            if (kind == 8) {
                throw new EOFException("closed by the server");
            } else if (kind == 9) {
                send(out, 10, data);
            } else if (kind <= 2) {
                message.write(data);
                if (message.size() > MAX_FRAME) {
                    throw new IOException("Message too long");
                }
                if ((first & 128) != 0) {
                    read(message.toString("UTF-8"));
                    message.reset();
                }
            }
        }
    }

    private void openWebSocket(DataInputStream in, OutputStream out) throws Exception {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = Base64.encodeToString(nonce, Base64.NO_WRAP);
        out.write(("GET /?version=2 HTTP/1.1\r\nHost: " + HOST + "\r\nUpgrade: websocket\r\n"
                + "Connection: Upgrade\r\nSec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n"
                + "Origin: https://finance.yahoo.com\r\nUser-Agent: Mozilla/5.0\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        out.flush();
        String status = line(in);
        String accept = "";
        for (String header = line(in); !header.isEmpty(); header = line(in)) {
            int colon = header.indexOf(':');
            if (colon > 0 && header.substring(0, colon).trim().equalsIgnoreCase("Sec-WebSocket-Accept")) {
                accept = header.substring(colon + 1).trim();
            }
        }
        byte[] expected = MessageDigest.getInstance("SHA-1")
                .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
        if (!status.contains(" 101") || !accept.equals(Base64.encodeToString(expected, Base64.NO_WRAP))) {
            throw new IOException("Not accepted: " + status);
        }
    }

    private static String line(DataInputStream in) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int c = in.readUnsignedByte(); c != '\n'; c = in.readUnsignedByte()) {
            if (c != '\r') {
                text.append((char) c);
            }
            if (text.length() > 8192) {
                throw new IOException("Header too long");
            }
        }
        return text.toString();
    }

    /** Messages from the client have to be masked, and these are always short. */
    private void send(OutputStream out, int kind, byte[] data) throws IOException {
        if (data.length > 65535) {
            throw new IOException("Message too long");
        }
        ByteBuffer frame = ByteBuffer.allocate(data.length + 8);
        frame.put((byte) (128 | kind));
        if (data.length < 126) {
            frame.put((byte) (128 | data.length));
        } else {
            frame.put((byte) (128 | 126)).putShort((short) data.length);
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        frame.put(mask);
        for (int i = 0; i < data.length; i++) {
            frame.put((byte) (data[i] ^ mask[i & 3]));
        }
        out.write(frame.array(), 0, frame.position());
        out.flush();
    }

    private void read(String text) {
        try {
            JSONObject json = new JSONObject(text);
            if (!json.optString("type").equals("pricing")) {
                return;
            }
            ByteBuffer data = ByteBuffer.wrap(Base64.decode(json.getString("message"), Base64.DEFAULT))
                    .order(ByteOrder.LITTLE_ENDIAN);
            String symbol = null;
            double price = Double.NaN;
            long hours = -1;
            while (data.hasRemaining()) {
                long tag = varint(data);
                int field = (int) (tag >>> 3);
                switch ((int) (tag & 7)) {
                    case 0:
                        long number = varint(data);
                        if (field == 7) {
                            hours = number;
                        }
                        break;
                    case 1:
                        data.getDouble();
                        break;
                    case 2:
                        byte[] bytes = new byte[(int) varint(data)];
                        data.get(bytes);
                        if (field == 1) {
                            symbol = new String(bytes, StandardCharsets.UTF_8);
                        }
                        break;
                    case 5:
                        float value = data.getFloat();
                        if (field == 2) {
                            price = value;
                        }
                        break;
                    default:
                        return;
                }
            }
            if (symbol != null && price > 0 && hours == REGULAR_HOURS && !stopped) {
                listener.onPrice(symbol, price);
            }
        } catch (Exception e) {
            Log.w(TAG, "Unreadable live price", e);
        }
    }

    private static long varint(ByteBuffer data) {
        long result = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            byte b = data.get();
            result |= (long) (b & 127) << shift;
            if (b >= 0) {
                return result;
            }
        }
        throw new IllegalArgumentException("Number too long");
    }
}
