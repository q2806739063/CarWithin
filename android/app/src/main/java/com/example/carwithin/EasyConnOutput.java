package com.example.carwithin;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streams the phone's CarLife picture to an EasyConn instrument such as the QJ Hong150.
 *
 * <p>Frames are encoded to H.264 with the platform encoder and handed to the instrument, which
 * pulls them one by one. A dropped TCP session is retried automatically: the instrument
 * firmware resets the connection every few seconds on some models, and the session must come
 * back without the user restarting the projection.
 */
final class EasyConnOutput {
    /** Callbacks for the hosting service. */
    interface Listener {
        void status(String message);
        void log(String message);
        /** Invoked when the session ended and no automatic retry will follow. */
        void finished(String message);
    }

    /** Reconnect backoff in seconds. */
    private static final float[] RETRY_DELAYS = { 1.5f, 3.0f, 5.0f };
    /** Give up after this many seconds without a successful connection. */
    private static final long RECONNECT_LIMIT_SECONDS = 180;

    private final Context context;
    private final Listener listener;
    private final EasyConnDiscovery.Endpoint endpoint;
    private final StreamProfile profile;
    private final MirrorSession.FrameSource source;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean stopped;
    private volatile Thread thread;
    private volatile EasyConnConnection connection;

    EasyConnOutput(Context context, EasyConnDiscovery.Endpoint endpoint, StreamProfile profile,
            MirrorSession.FrameSource source, Listener listener) {
        this.context = context.getApplicationContext();
        this.endpoint = endpoint;
        this.profile = profile;
        this.source = source;
        this.listener = listener;
    }

    void start() {
        thread = worker.submit(() -> run());
    }

    void stop() {
        stopped = true;
        EasyConnConnection current = connection;
        if (current != null) current.close();
        worker.shutdownNow();
    }

    private void run() {
        int attempt = 0;
        long disconnectedSince = 0;
        try {
            while (!stopped) {
                EasyConnConnection session = new EasyConnConnection(context, new EasyConnConnection.Listener() {
                    @Override public void log(String message) { listener.log(message); }
                    @Override public void stats(String message) { listener.status(message); }
                }, endpoint.localAddress(), endpoint.address());
                connection = session;
                try {
                    session.start();
                    disconnectedSince = 0;
                    attempt = 0;
                    pump(session);
                } catch (Exception e) {
                    if (stopped) break;
                    long now = System.currentTimeMillis();
                    if (disconnectedSince == 0) disconnectedSince = now;
                    listener.log("EasyConn 输出中断（" + describe(e) + "），即将自动重连");
                    listener.status("EasyConn 断开，正在重连…");
                    if (now - disconnectedSince >= RECONNECT_LIMIT_SECONDS * 1000L) {
                        listener.log("EasyConn 连续 3 分钟无法连接仪表，已停止以节省后台资源");
                        listener.finished("EasyConn 持续连接失败，已自动停止");
                        break;
                    }
                } finally {
                    connection = null;
                    session.close();
                }
                if (stopped) break;
                float delay = RETRY_DELAYS[Math.min(attempt, RETRY_DELAYS.length - 1)];
                attempt++;
                try { Thread.sleep((long) (delay * 1000)); } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        } finally {
            source.close();
        }
    }

    /** Encodes frames and hands them to the instrument until the session breaks. */
    private void pump(EasyConnConnection session) throws Exception {
        int width = session.captureWidth();
        int height = session.captureHeight();
        int fps = session.captureFPS() > 0 ? session.captureFPS() : profile.fps();
        listener.status("正在投屏 · " + width + "×" + height + " · H.264");
        listener.log("编码器目标 " + width + "×" + height + " Baseline / " + fps + "fps / "
                + profile.bitrate() / 1000 + "kbps");

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        MediaCodec codec = null;
        GpuEncoderSurface gpu = null;
        int[] rgb = null;
        byte[] yRow = null;
        try {
            MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, profile.bitrate());
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            format.setInteger(MediaFormat.KEY_PRIORITY, 0);
            format.setInteger(MediaFormat.KEY_LATENCY, 1);
            if (android.os.Build.VERSION.SDK_INT >= 29) format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
            format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
            int level = profile.avcLevel();
            format.setInteger(MediaFormat.KEY_LEVEL,
                    level == 30 ? MediaCodecInfo.CodecProfileLevel.AVCLevel3
                            : level == 31 ? MediaCodecInfo.CodecProfileLevel.AVCLevel31
                                    : MediaCodecInfo.CodecProfileLevel.AVCLevel4);
            String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
            if (name == null) throw new IOException("本机没有支持此配置的 H.264 编码器");
            codec = MediaCodec.createByCodecName(name);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            try {
                gpu = new GpuEncoderSurface(codec.createInputSurface(), width, height);
                codec.start();
            } catch (Exception e) {
                if (gpu != null) { gpu.close(); gpu = null; }
                if (codec != null) { codec.release(); codec = null; }
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
                name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
                if (name == null) throw new IOException("本机没有支持此配置的 H.264 编码器");
                codec = MediaCodec.createByCodecName(name);
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                codec.start();
                rgb = new int[width * height];
                yRow = new byte[width];
            }
            listener.log("编码器 " + name + "，" + width + "×" + height + " Baseline / " + fps + "fps");

            byte[] csd = new byte[0];
            ByteArrayOutputStream partial = new ByteArrayOutputStream();
            long nextFrame = System.currentTimeMillis();
            int frames = 0;
            boolean keyFrame = true;
            while (!stopped) {
                long now = System.currentTimeMillis();
                if (now >= nextFrame) {
                    if (source.draw(canvas, paint, frames)) {
                        int input = gpu != null ? 0 : codec.dequeueInputBuffer(0);
                        if (input >= 0) {
                            long pts = now * 1000;
                            if (gpu != null) {
                                gpu.submit(bitmap, pts, source.freshFrame());
                            } else {
                                bitmap.getPixels(rgb, 0, width, 0, 0, width, height);
                                Image image = codec.getInputImage(input);
                                if (image == null) throw new IOException("编码器未提供 YUV 输入图像");
                                try {
                                    writeYuv(image, rgb, width, height, yRow);
                                } finally { image.close(); }
                                codec.queueInputBuffer(input, 0, width * height * 3 / 2, pts, 0);
                            }
                        }
                        source.submitted();
                        nextFrame = System.currentTimeMillis() + 1000L / Math.max(1, fps);
                    }
                }
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int output;
                while ((output = codec.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat actual = codec.getOutputFormat();
                        csd = new byte[0];
                        for (String key : new String[] { "csd-0", "csd-1" }) {
                            if (actual.containsKey(key)) {
                                csd = Avc.join(csd, Avc.annexB(Avc.bytes(actual.getByteBuffer(key))));
                            }
                        }
                        continue;
                    }
                    if (output < 0) continue;
                    byte[] data;
                    try {
                        ByteBuffer buffer = codec.getOutputBuffer(output);
                        if (buffer == null || info.size == 0) continue;
                        buffer.position(info.offset);
                        buffer.limit(info.offset + info.size);
                        data = Avc.bytes(buffer);
                    } finally {
                        codec.releaseOutputBuffer(output, false);
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        csd = Avc.annexB(data);
                        continue;
                    }
                    boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                    partial.write(data, 0, data.length);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_PARTIAL_FRAME) != 0) continue;
                    byte[] annexB = Avc.annexB(partial.toByteArray());
                    partial.reset();
                    if (key && (!Avc.hasNal(annexB, 7) || !Avc.hasNal(annexB, 8))) annexB = Avc.join(csd, annexB);
                    keyFrame = keyFrame || key;
                    if (keyFrame && !Avc.hasNal(annexB, 7)) annexB = Avc.join(csd, annexB);
                    session.sendH264(annexB);
                    keyFrame = false;
                    frames++;
                }
            }
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
            }
            if (gpu != null) gpu.close();
            if (bitmap != null) bitmap.recycle();
        }
    }

    /** Converts an ARGB bitmap into the encoder's YUV420 planes. */
    private static void writeYuv(Image image, int[] rgb, int width, int height, byte[] yRow) {
        Image.Plane[] planes = image.getPlanes();
        if (planes.length != 3) throw new IllegalStateException("不是三平面 YUV420 图像");
        ByteBuffer y = planes[0].getBuffer(), u = planes[1].getBuffer(), v = planes[2].getBuffer();
        int y0 = y.position(), u0 = u.position(), v0 = v.position();
        int ys = planes[0].getRowStride(), yp = planes[0].getPixelStride();
        int us = planes[1].getRowStride(), up = planes[1].getPixelStride();
        int vs = planes[2].getRowStride(), vp = planes[2].getPixelStride();
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                int color = rgb[row * width + col], r = (color >> 16) & 255, g = (color >> 8) & 255, b = color & 255;
                byte luma = (byte) clamp(((66 * r + 129 * g + 25 * b + 128) >> 8) + 16);
                if (yp == 1) yRow[col] = luma; else y.put(y0 + row * ys + col * yp, luma);
                if ((row & 1) == 0 && (col & 1) == 0) {
                    int ar = 0, ag = 0, ab = 0;
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dx = 0; dx < 2; dx++) {
                            int p = rgb[(row + dy) * width + col + dx];
                            ar += (p >> 16) & 255; ag += (p >> 8) & 255; ab += p & 255;
                        }
                    }
                    ar /= 4; ag /= 4; ab /= 4;
                    u.put(u0 + (row / 2) * us + (col / 2) * up, (byte) clamp(((-38 * ar - 74 * ag + 112 * ab + 128) >> 8) + 128));
                    v.put(v0 + (row / 2) * vs + (col / 2) * vp, (byte) clamp(((112 * ar - 94 * ag - 18 * ab + 128) >> 8) + 128));
                }
            }
            if (yp == 1) { y.position(y0 + row * ys); y.put(yRow, 0, width); }
        }
    }

    private static int clamp(int n) { return Math.max(0, Math.min(255, n)); }

    private static String describe(Exception e) {
        String message = e.getMessage();
        return message == null || message.isEmpty() ? e.getClass().getSimpleName() : message;
    }
}
