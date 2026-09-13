package kat.respect.b2.module.modules.misc.discordpresence;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.Channels;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class DiscordIpcClient {

    private static final int OP_HANDSHAKE = 0;
    private static final int OP_FRAME = 1;
    private static final int OP_CLOSE = 2;
    private static final int OP_PING = 3;
    private static final int OP_PONG = 4;
    private static final int MAX_FRAME = 1 << 20;
    private static final long RETRY_MS = 8_000L;
    private static final long RATE_LIMIT_MS = 15_000L;

    public static final class Presence {
        public final String details;
        public final String state;
        public final long startTimestamp;
        public final String largeImage;
        public final String largeText;
        public final String smallImage;
        public final String smallText;

        public Presence(String details, String state, long startTimestamp,
                        String largeImage, String largeText, String smallImage, String smallText) {
            this.details = details;
            this.state = state;
            this.startTimestamp = startTimestamp;
            this.largeImage = largeImage;
            this.largeText = largeText;
            this.smallImage = smallImage;
            this.smallText = smallText;
        }
    }

    private interface Transport {
        InputStream in();

        OutputStream out();

        void close();
    }

    private final Object writeLock = new Object();

    private volatile boolean running;
    private volatile boolean connected;
    private volatile String clientId = "";
    private volatile Transport transport;
    private volatile Presence desired;
    private volatile long lastSentAt;
    private volatile String lastJson;

    private Thread managerThread;
    private Thread readerThread;

    public synchronized void start(String clientId) {
        stop();
        this.clientId = clientId == null ? "" : clientId.trim();
        if (this.clientId.isEmpty()) return;
        this.running = true;
        this.connected = false;
        this.lastSentAt = 0L;
        this.lastJson = null;
        this.managerThread = new Thread(this::runLoop, "respect-discord-rpc");
        this.managerThread.setDaemon(true);
        this.managerThread.start();
    }

    public synchronized void stop() {
        if (running && connected) {
            try {
                writeFrame(OP_FRAME, clearJson().getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
        }
        running = false;
        connected = false;
        closeTransport();
        if (managerThread != null) managerThread.interrupt();
        if (readerThread != null) readerThread.interrupt();
        managerThread = null;
        readerThread = null;
    }

    public boolean isConnected() {
        return connected;
    }

    public void setPresence(String details, String state, long startTimestamp,
                            String largeImage, String largeText, String smallImage, String smallText) {
        desired = new Presence(details, state, startTimestamp, largeImage, largeText, smallImage, smallText);
    }

    public void clearPresence() {
        desired = null;
    }

    private void runLoop() {
        while (running) {
            try {
                transport = openTransport();
                if (transport == null) {
                    sleep(RETRY_MS);
                    continue;
                }
                writeFrame(OP_HANDSHAKE, handshakeJson().getBytes(StandardCharsets.UTF_8));
                lastSentAt = 0L;
                lastJson = null;
                connected = true;
                startReader();
                pushPresence(true);
                while (running && connected) {
                    pushPresence(false);
                    sleep(1_000L);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ignored) {
            }
            connected = false;
            closeTransport();
            if (!running) return;
            try {
                sleep(RETRY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void startReader() {
        readerThread = new Thread(() -> {
            Transport current = transport;
            try {
                InputStream in = current.in();
                while (running && connected && current == transport) {
                    Frame frame = readFrame(in);
                    if (frame.opcode == OP_PING) {
                        writeFrame(OP_PONG, new byte[0]);
                    } else if (frame.opcode == OP_CLOSE) {
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
            connected = false;
        }, "respect-discord-rpc-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void pushPresence(boolean force) {
        if (!connected || transport == null) return;

        Presence presence = desired;
        String json;
        if (presence == null) {
            if (lastJson == null) return;
            json = clearJson();
        } else {
            json = activityJson(presence);
        }

        long now = System.currentTimeMillis();
        if (!force && json.equals(lastJson)) return;
        if (!force && now - lastSentAt < RATE_LIMIT_MS) return;

        try {
            writeFrame(OP_FRAME, json.getBytes(StandardCharsets.UTF_8));
            lastSentAt = now;
            lastJson = json;
        } catch (IOException e) {
            connected = false;
        }
    }

    private String handshakeJson() {
        return "{\"v\":1,\"client_id\":\"" + escape(clientId) + "\"}";
    }

    private String clearJson() {
        return "{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":" + ProcessHandle.current().pid()
                + ",\"activity\":null},\"nonce\":\"" + UUID.randomUUID() + "\"}";
    }

    private String activityJson(Presence presence) {
        StringBuilder activity = new StringBuilder(192);
        activity.append('{');

        boolean first = true;
        first = appendString(activity, first, "details", presence.details);
        first = appendString(activity, first, "state", presence.state);

        if (presence.startTimestamp > 0L) {
            if (!first) activity.append(',');
            activity.append("\"timestamps\":{\"start\":").append(presence.startTimestamp).append('}');
            first = false;
        }

        StringBuilder assets = new StringBuilder(128);
        boolean assetFirst = true;
        assetFirst = appendString(assets, assetFirst, "large_image", presence.largeImage);
        assetFirst = appendString(assets, assetFirst, "large_text", presence.largeText);
        assetFirst = appendString(assets, assetFirst, "small_image", presence.smallImage);
        appendString(assets, assetFirst, "small_text", presence.smallText);

        if (assets.length() > 0) {
            if (!first) activity.append(',');
            activity.append("\"assets\":{").append(assets).append('}');
        }

        activity.append('}');

        return "{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":" + ProcessHandle.current().pid()
                + ",\"activity\":" + activity + "},\"nonce\":\"" + UUID.randomUUID() + "\"}";
    }

    private static boolean appendString(StringBuilder sb, boolean first, String key, String value) {
        if (value == null || value.isEmpty()) return first;
        if (!first) sb.append(',');
        sb.append('"').append(key).append("\":\"").append(escape(limit(value, 128))).append('"');
        return false;
    }

    private static String limit(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private void writeFrame(int opcode, byte[] body) throws IOException {
        Transport current = transport;
        if (current == null) throw new IOException("not connected");
        synchronized (writeLock) {
            OutputStream out = current.out();
            ByteBuffer header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            header.putInt(opcode);
            header.putInt(body.length);
            out.write(header.array());
            out.write(body);
            out.flush();
        }
    }

    private static Frame readFrame(InputStream in) throws IOException {
        byte[] headerBytes = readFully(in, 8);
        ByteBuffer header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN);
        int opcode = header.getInt();
        int length = header.getInt();
        if (length < 0 || length > MAX_FRAME) throw new IOException("bad frame length " + length);
        byte[] body = readFully(in, length);
        return new Frame(opcode, body);
    }

    private static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(data, offset, length - offset);
            if (read < 0) throw new EOFException("discord ipc closed");
            offset += read;
        }
        return data;
    }

    private void closeTransport() {
        Transport current = transport;
        transport = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void sleep(long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    private static Transport openTransport() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.contains("win") ? openWindows() : openUnix();
    }

    private static Transport openUnix() {
        List<String> dirs = new ArrayList<>();
        String xdg = System.getenv("XDG_RUNTIME_DIR");
        if (xdg != null && !xdg.isBlank()) {
            dirs.add(xdg);
            dirs.add(xdg + "/snap.discord");
            dirs.add(xdg + "/app/com.discordapp.Discord");
            dirs.add(xdg + "/app/com.discordapp.DiscordCanary");
        }
        String tmp = System.getenv("TMPDIR");
        if (tmp != null && !tmp.isBlank()) {
            dirs.add(tmp.endsWith("/") ? tmp.substring(0, tmp.length() - 1) : tmp);
        }
        dirs.add("/tmp");

        for (String dir : dirs) {
            for (int i = 0; i < 10; i++) {
                Path path = Path.of(dir, "discord-ipc-" + i);
                try {
                    SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
                    channel.connect(UnixDomainSocketAddress.of(path));
                    return new Transport() {
                        @Override
                        public InputStream in() {
                            return Channels.newInputStream(channel);
                        }

                        @Override
                        public OutputStream out() {
                            return Channels.newOutputStream(channel);
                        }

                        @Override
                        public void close() {
                            try {
                                channel.close();
                            } catch (IOException ignored) {
                            }
                        }
                    };
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static Transport openWindows() {
        for (int i = 0; i < 10; i++) {
            try {
                RandomAccessFile pipe = new RandomAccessFile("\\\\.\\pipe\\discord-ipc-" + i, "rw");
                return new Transport() {
                    @Override
                    public InputStream in() {
                        return new InputStream() {
                            @Override
                            public int read() throws IOException {
                                int value = pipe.read();
                                if (value < 0) throw new EOFException("discord ipc closed");
                                return value;
                            }

                            @Override
                            public int read(byte[] b, int off, int len) throws IOException {
                                return pipe.read(b, off, len);
                            }
                        };
                    }

                    @Override
                    public OutputStream out() {
                        return new OutputStream() {
                            @Override
                            public void write(int b) throws IOException {
                                pipe.write(b);
                            }

                            @Override
                            public void write(byte[] b, int off, int len) throws IOException {
                                pipe.write(b, off, len);
                            }
                        };
                    }

                    @Override
                    public void close() {
                        try {
                            pipe.close();
                        } catch (IOException ignored) {
                        }
                    }
                };
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private static final class Frame {
        final int opcode;
        final byte[] body;

        Frame(int opcode, byte[] body) {
            this.opcode = opcode;
            this.body = body;
        }
    }
}
