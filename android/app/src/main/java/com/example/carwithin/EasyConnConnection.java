package com.example.carwithin;

import android.content.Context;

import org.json.JSONObject;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;

/**
 * EasyConn (Carbit) session used by the QJ Hong150 7-inch TFT.
 *
 * <p>This is the Android counterpart of the iOS {@code PxcConnection} with the
 * {@code qjHong150} variant. The topology was captured from the real instrument:
 * <ol>
 *   <li>the phone listens on 10922 (control), 10921 (media) and 10920 (video);</li>
 *   <li>the phone probes the instrument on 10930 with 0x70000010 and expects
 *       {@code {"status":true}} in the 0x70000011 answer;</li>
 *   <li>the instrument calls back on all three ports and drives the control handshake
 *       (channel selection, identity, serial check, time synchronisation).</li>
 * </ol>
 *
 * <p>The instrument firmware resets the TCP session when a 10922 channel stays idle for a few
 * seconds, so an empty 0x70000000 frame is sent to both CAR_CTRL and CAR_DATA every two seconds.
 */
final class EasyConnConnection implements AutoCloseable {
    /** Listener for session events; mirrors {@link MirrorSession.Listener}. */
    interface Listener {
        void log(String message);
        void stats(String message);
    }

    private static final int PORT_CONTROL = 10922;
    private static final int PORT_MEDIA = 10921;
    private static final int PORT_VIDEO = 10920;
    private static final int PORT_PROBE = 10930;

    private final Context context;
    private final Listener listener;
    private final Inet4Address localAddress;
    private final Inet4Address remoteAddress;
    private final List<Closeable> resources = new CopyOnWriteArrayList<>();
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final CountDownLatch identified = new CountDownLatch(1);
    private final CountDownLatch mediaConfigured = new CountDownLatch(1);
    private final CountDownLatch mediaStarted = new CountDownLatch(1);
    private final CountDownLatch videoArrived = new CountDownLatch(1);

    private volatile Socket controlChannel;
    private volatile Socket dataChannel;
    private volatile Socket videoChannel;
    private volatile ScheduledFuture<?> heartbeatTask;
    private volatile boolean closed;
    private volatile IOException failure;
    private volatile int negotiatedWidth = 800;
    private volatile int negotiatedHeight = 480;
    private volatile int negotiatedFPS = 30;
    private volatile boolean switchFrontPending = true;

    private KeyPair keys;
    private String phoneId;

    EasyConnConnection(Context context, Listener listener, Inet4Address localAddress, Inet4Address remoteAddress) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.localAddress = localAddress;
        this.remoteAddress = remoteAddress;
    }

    int captureWidth() { return negotiatedWidth; }

    int captureHeight() { return negotiatedHeight; }

    int captureFPS() { return negotiatedFPS; }

    /** Connects the session and blocks until the instrument completed the media negotiation. */
    void start() throws Exception {
        loadIdentity();
        for (int port : new int[] { PORT_CONTROL, PORT_MEDIA, PORT_VIDEO }) {
            ServerSocket server = track(new ServerSocket());
            server.setReuseAddress(true);
            try {
                server.bind(new InetSocketAddress(localAddress, port));
            } catch (BindException e) {
                throw new IOException("EasyConn TCP " + port + " 被占用，请强制退出「钱江智行」后重试", e);
            }
            threads.execute(() -> accept(server, port));
        }
        listener.log("EasyConn TCP 已监听 " + localAddress.getHostAddress() + "：" + PORT_CONTROL + "/"
                + PORT_MEDIA + "/" + PORT_VIDEO + "，正在探测仪表");

        probe();

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        while (!closed && failure == null
                && (identified.getCount() != 0 || mediaConfigured.getCount() != 0
                        || mediaStarted.getCount() != 0 || videoArrived.getCount() != 0)) {
            if (System.nanoTime() >= deadline) {
                throw new IOException("EasyConn 仪表未完成媒体协商（身份=" + (identified.getCount() == 0)
                        + "，媒体配置=" + (mediaConfigured.getCount() == 0)
                        + "，开流=" + (mediaStarted.getCount() == 0)
                        + "，视频回连=" + (videoArrived.getCount() == 0)
                        + "），请确认仪表停在「手机互联」页面并强制退出「钱江智行」");
            }
            Thread.sleep(50);
        }
        check();
        listener.log("EasyConn 媒体协商完成，" + negotiatedWidth + "×" + negotiatedHeight + "@" + negotiatedFPS
                + "，等待仪表逐帧请求");
    }

    /** Sends the 10930 probe frame and verifies the instrument's acceptance. */
    private void probe() throws Exception {
        IOException last = null;
        for (int attempt = 1; attempt <= 4; attempt++) {
            try (Socket socket = new Socket()) {
                socket.bind(new InetSocketAddress(localAddress, 0));
                socket.connect(new InetSocketAddress(remoteAddress, PORT_PROBE), 3000);
                socket.setSoTimeout(4000);
                OutputStream out = socket.getOutputStream();
                out.write(PxcProtocol.control(PxcProtocol.PROBE, new JSONObject()
                        .put("phoneType", "Android")
                        .put("packageName", context.getPackageName())
                        .toString()));
                out.flush();
                TailingProtocol.Message reply = TailingProtocol.read(socket.getInputStream(), false);
                String text = new String(reply.payload(), StandardCharsets.UTF_8);
                listener.log("EasyConn 探测#" + attempt + " ← 0x" + Integer.toHexString(reply.command()) + " " + text);
                if (reply.command() != PxcProtocol.PROBE_ACK) {
                    throw new IOException("仪表拒绝了投屏探测：" + text);
                }
                JSONObject json = new JSONObject(text);
                if (!json.optBoolean("status")) throw new IOException("仪表拒绝了投屏探测：" + text);
                listener.log("仪表同意投屏，正在等它回连 10922/10921/10920");
                return;
            } catch (Exception e) {
                last = e instanceof IOException ? (IOException) e : new IOException(e);
                listener.log("EasyConn 探测仪表 " + remoteAddress.getHostAddress() + ":" + PORT_PROBE
                        + " 第 " + attempt + " 次失败：" + last.getMessage());
                if (attempt < 4) Thread.sleep(1200);
            }
        }
        throw last != null ? last : new IOException("探测仪表失败");
    }

    private void loadIdentity() throws Exception {
        synchronized (EasyConnConnection.class) {
            android.content.SharedPreferences prefs = context.getSharedPreferences("easyconn_identity", Context.MODE_PRIVATE);
            String pub = prefs.getString("public", null), priv = prefs.getString("private", null);
            if (pub != null && priv != null) {
                KeyFactory factory = KeyFactory.getInstance("RSA");
                keys = new KeyPair(
                        factory.generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(pub))),
                        factory.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(priv))));
            } else {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(1024);
                keys = generator.generateKeyPair();
            }
            phoneId = prefs.getString("phone_id", null);
            if (phoneId == null) phoneId = UUID.randomUUID().toString();
            prefs.edit()
                    .putString("public", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()))
                    .putString("private", Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()))
                    .putString("phone_id", phoneId)
                    .apply();
        }
    }

    private <T extends Closeable> T track(T closeable) throws IOException {
        resources.add(closeable);
        if (closed) { closeable.close(); throw new IOException("EasyConn 会话已停止"); }
        return closeable;
    }

    private void accept(ServerSocket server, int port) {
        try {
            while (!closed) {
                Socket socket = track(server.accept());
                if (!remoteAddress.equals(socket.getInetAddress())) { socket.close(); continue; }
                socket.setTcpNoDelay(true);
                listener.log("★ 仪表回连 TCP" + port + "（来自 " + remoteAddress.getHostAddress() + "）");
                if (port == PORT_VIDEO) {
                    if (videoChannel != null) { socket.close(); continue; }
                    videoChannel = socket;
                    videoArrived.countDown();
                } else if (port == PORT_MEDIA) {
                    threads.execute(() -> media(socket));
                } else {
                    threads.execute(() -> serve(socket, port));
                }
            }
        } catch (Exception e) { fail(e); }
    }

    /** Serves the 10922 control channel. */
    private void serve(Socket socket, int port) {
        try {
            InputStream in = socket.getInputStream();
            while (!closed) {
                TailingProtocol.Message request = TailingProtocol.read(in, false);
                control(socket, request);
            }
        } catch (EOFException e) {
            if (!closed) listener.log("EasyConn 控制通道已关闭");
        } catch (Exception e) {
            if (!closed) listener.log("EasyConn 控制通道中断：" + e.getMessage());
            fail(e);
        }
    }

    private void control(Socket socket, TailingProtocol.Message request) throws Exception {
        int command = request.command();
        switch (command) {
            case PxcProtocol.CHANNEL_CONTROL:
                reply(socket, command, null);
                controlChannel = socket;
                startProactiveHeartbeat();
                listener.log("主控制通道握手 0x00010000 → 0x00010001");
                break;
            case PxcProtocol.CHANNEL_DATA:
                reply(socket, command, null);
                dataChannel = socket;
                startProactiveHeartbeat();
                listener.log("数据通道握手 0x00020000 → 0x00020001");
                break;
            case PxcProtocol.CLIENT_INFO: {
                String encoded = new String(request.payload(), StandardCharsets.UTF_8);
                listener.log("★ 仪表自报身份：" + (encoded.length() > 240 ? encoded.substring(0, 240) : encoded));
                JSONObject identity = new JSONObject(encoded);
                String huid = identity.optString("HUID", identity.optString("huid", ""));
                if (huid.isEmpty()) throw new IOException("仪表自报身份缺少 HUID");
                reply(socket, command, clientInfo(identity, huid));
                identified.countDown();
                listener.log("仪表型号=" + identity.optString("HUName", "-")
                        + " HUID=" + huid
                        + " channel=" + identity.optString("channel", "-")
                        + " flavor=" + identity.optString("flavor", "-")
                        + "，已回应本机 RSA 身份");
                break;
            }
            case PxcProtocol.CLIENT_INFO_ACK:
                listener.log("仪表下发 0x00010040：" + new String(request.payload(), StandardCharsets.UTF_8));
                reply(socket, command, null);
                listener.log("→ 已回 0x00010041");
                break;
            case PxcProtocol.QUERY_TIME:
                listener.log("仪表请求同步时间");
                reply(socket, command, PxcProtocol.queryTimeReply());
                break;
            case PxcProtocol.HEARTBEAT:
                reply(socket, command, null);
                break;
            case 0x103e0: {
                String encoded = new String(request.payload(), StandardCharsets.UTF_8);
                listener.log("SN 校验：" + encoded);
                String sn = "";
                try { sn = new JSONObject(encoded).optString("sn", ""); } catch (Exception ignored) { }
                reply(socket, command, null);
                write(socket, PxcProtocol.control(PxcProtocol.SERIAL_RESULT, PxcProtocol.serialResult(sn)));
                listener.log("→ SN 校验通过");
                break;
            }
            default:
                if (PxcProtocol.needsGenericAck(command)) {
                    logger(String.format(java.util.Locale.ROOT,
                            "控制通道未命名命令 0x%08x（%d 字节）", command, request.payload().length));
                    reply(socket, command, null);
                    logger(String.format(java.util.Locale.ROOT, "→ 已回 0x%08x", command + 1));
                } else {
                    logger(String.format(java.util.Locale.ROOT, "控制通道未命名命令 0x%08x 已忽略", command));
                }
                break;
        }
    }

    private String clientInfo(JSONObject identity, String huid) throws Exception {
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, keys.getPrivate());
        byte[] raw = huid.getBytes(StandardCharsets.UTF_8);
        if (raw.length > 117) throw new IOException("仪表身份长度异常");
        byte[] signature = rsa.doFinal(raw);
        return new JSONObject()
                .put("pxcVersion", "1.0.2")
                .put("phoneUUID", phoneId)
                .put("phoneBrand", android.os.Build.BRAND)
                .put("phoneModel", android.os.Build.MODEL)
                .put("phoneOsVersion", Integer.toString(android.os.Build.VERSION.SDK_INT))
                .put("phoneOs", "Android")
                .put("package", context.getPackageName())
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("token", 0)
                .put("pubkey", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()))
                .put("encryptedHUID", Base64.getEncoder().encodeToString(signature))
                .put("bluetoothName", "CarWithin")
                .put("supportH264IFrame", true)
                .put("supportFunction", 0)
                .put("appVersionFingerPrint", "carwithin")
                .toString();
    }

    /** Serves the 10921 media channel. */
    private void media(Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (!closed) {
                TailingProtocol.Auxiliary request = TailingProtocol.readAuxiliary(in);
                int command = request.command(), token = request.token();
                byte[] payload = request.payload();
                switch (command) {
                    case PxcProtocol.CONFIG_CAPTURE: {
                        PxcProtocol.CaptureConfiguration capture = PxcProtocol.captureConfiguration(payload, true);
                        negotiatedWidth = capture.alignedWidth();
                        negotiatedHeight = capture.alignedHeight();
                        negotiatedFPS = capture.fps();
                        out.write(TailingProtocol.auxiliary(PxcProtocol.CONFIG_CAPTURE + 1, token, capture.replyPayload()));
                        out.flush();
                        mediaConfigured.countDown();
                        logger("仪表要求 " + capture.width() + "×" + capture.height()
                                + "，原始帧率=" + (payload.length >= 8 ? capture.fps() : "缺省")
                                + " → 回 17（" + negotiatedWidth + "×" + negotiatedHeight + "）");
                        sendSwitchFront();
                        break;
                    }
                    case PxcProtocol.DATA_START:
                        out.write(TailingProtocol.auxiliary(PxcProtocol.DATA_START + 1, token, null));
                        out.flush();
                        mediaStarted.countDown();
                        logger("仪表要求开流，已回 113（等待仪表逐帧拉画面）");
                        break;
                    case PxcProtocol.MEDIA_HEARTBEAT:
                        out.write(TailingProtocol.auxiliary(PxcProtocol.MEDIA_HEARTBEAT + 1, token, null));
                        out.flush();
                        break;
                    case PxcProtocol.GET_VERSION: {
                        ByteBuffer body = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
                        body.putInt(3).putInt(1);
                        out.write(TailingProtocol.auxiliary(PxcProtocol.GET_VERSION + 1, token, body.array()));
                        out.flush();
                        break;
                    }
                    case PxcProtocol.CONFIG_EXTEND:
                        out.write(TailingProtocol.auxiliary(PxcProtocol.CONFIG_EXTEND + 1, token,
                                "{\"state\":0}".getBytes(StandardCharsets.UTF_8)));
                        out.flush();
                        logger("扩展采集配置 " + payload.length + " 字节 → 回 97");
                        break;
                    default:
                        logger("媒体通道未命名命令 " + command + "（" + payload.length + " 字节）");
                        break;
                }
            }
        } catch (EOFException e) {
            if (!closed) listener.log("EasyConn 媒体通道已关闭");
        } catch (Exception e) {
            if (!closed) listener.log("EasyConn 媒体通道中断：" + e.getMessage());
            fail(e);
        }
    }

    /**
     * Sends 0x000201d0 on the P2C channel so the instrument switches to the mirror page.
     *
     * <p>Only EasyConn instruments need this; the channel may not be ready yet, so the request
     * is remembered and sent as soon as CAR_DATA arrives.
     */
    private void sendSwitchFront() {
        Socket target = dataChannel;
        if (target == null) { switchFrontPending = true; return; }
        try {
            write(target, PxcProtocol.control(PxcProtocol.SWITCH_FRONT));
            switchFrontPending = false;
            logger("→ 已发 0x000201d0 SWITCH_FRONT");
        } catch (IOException e) {
            switchFrontPending = true;
        }
    }

    /**
     * Starts the dual-channel proactive keepalive.
     *
     * <p>The instrument firmware resets the TCP session when CAR_CTRL or CAR_DATA stays idle for
     * a few seconds, so both channels receive an empty 0x70000000 frame every two seconds.
     */
    private void startProactiveHeartbeat() {
        synchronized (this) {
            if (heartbeatTask != null || closed) return;
            heartbeatTask = threads.scheduleAtFixedRate(() -> {
                try { sendProactiveBeats(); } catch (Exception ignored) { }
            }, 2, 2, TimeUnit.SECONDS);
        }
        listener.log("双通道保活已开启（每 2 秒，CAR_CTRL/CAR_DATA）");
    }

    private void sendProactiveBeats() {
        if (closed || failure != null) return;
        Socket ctrl = controlChannel;
        Socket data = dataChannel;
        List<Socket> targets = new ArrayList<>();
        if (ctrl != null) targets.add(ctrl);
        if (data != null && data != ctrl) targets.add(data);
        for (Socket socket : targets) {
            try { write(socket, PxcProtocol.control(PxcProtocol.HEARTBEAT)); }
            catch (IOException e) {
                if (!closed) listener.log("主动心跳发送失败：" + e.getMessage());
            }
        }
    }

    /** Waits for the instrument to request the next frame and answers with one H.264 access unit. */
    void sendH264(byte[] annexB) throws IOException {
        check();
        Socket socket = videoChannel;
        if (socket == null) throw new IOException("EasyConn 视频通道未连接");
        socket.setSoTimeout(10000);
        TailingProtocol.Auxiliary request = TailingProtocol.readAuxiliary(socket.getInputStream());
        if (request.command() != PxcProtocol.DATA_NEXT) {
            throw new IOException("EasyConn 逐帧请求格式不匹配：" + request.command());
        }
        OutputStream out = socket.getOutputStream();
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(annexB.length).array());
        out.write(annexB);
        out.flush();
        if (switchFrontPending) sendSwitchFront();
    }

    /** Writes a raw frame to the socket under a per-socket lock. */
    private void write(Socket socket, byte[] frame) throws IOException {
        synchronized (socket) {
            socket.getOutputStream().write(frame);
            socket.getOutputStream().flush();
        }
    }

    /** Replies with {@code command + 1}. */
    private void reply(Socket socket, int command, String json) throws IOException {
        write(socket, json == null ? PxcProtocol.control(command + 1) : PxcProtocol.control(command + 1, json));
    }

    private void logger(String message) {
        listener.log(message);
    }

    private void check() throws IOException {
        if (failure != null) throw failure;
        if (closed) throw new IOException("EasyConn 会话已停止");
    }

    private void fail(Exception e) {
        if (!closed) {
            failure = e instanceof IOException ? (IOException) e : new IOException(e);
            close();
        }
    }

    @Override public void close() {
        closed = true;
        ScheduledFuture<?> task;
        synchronized (this) {
            task = heartbeatTask;
            heartbeatTask = null;
        }
        if (task != null) task.cancel(false);
        controlChannel = null;
        dataChannel = null;
        videoChannel = null;
        for (Closeable closeable : resources) {
            try { closeable.close(); } catch (IOException ignored) { }
        }
        threads.shutdownNow();
    }
}
