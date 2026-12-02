package com.example.carwithin;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import org.json.JSONObject;

/**
 * PXC / EasyConn control-plane helpers shared by every TCP instrument transport.
 *
 * <p>The wire format was captured from a real QJ Hong150 instrument (EasyConn, modelid 38501)
 * and matches the iOS implementation in {@code App/PxcConnection.swift}. Everything here is
 * deliberately free of Android dependencies so it can be unit tested on the JVM.
 */
public final class PxcProtocol {
    private PxcProtocol() {}

    // Control commands.
    public static final int CHANNEL_CONTROL = 0x00010000;
    public static final int CHANNEL_DATA = 0x00020000;
    public static final int CLIENT_INFO = 0x00010010;
    public static final int CLIENT_INFO_ACK = 0x00010040;
    public static final int QUERY_TIME = 0x00010450;
    public static final int SERIAL_RESULT = 0x000201c0;
    public static final int SWITCH_FRONT = 0x000201d0;
    public static final int HEARTBEAT = 0x70000000;
    public static final int PROBE = 0x70000010;
    public static final int PROBE_ACK = 0x70000011;

    // Media (auxiliary) commands.
    public static final int CONFIG_CAPTURE = 16;
    public static final int GET_VERSION = 48;
    public static final int MEDIA_HEARTBEAT = 64;
    public static final int CONFIG_EXTEND = 96;
    public static final int DATA_START = 112;
    public static final int DATA_NEXT = 114;

    /**
     * The instrument's rules for unnamed commands: an even command is a request and must be
     * answered with {@code command + 1}. Odd commands are responses, and the 0x80/0x60 command
     * ranges carry errors or pushes, so they are never acknowledged.
     */
    public static boolean needsGenericAck(int command) {
        if ((command & 1) == 1) return false;
        int high = command & 0xff000000;
        if (high == 0x80000000 || high == 0x60000000) return false;
        switch (command) {
            case 0x00040010:
            case 0x00030020:
            case 0x00030030:
            case 0x00030040:
            case 0x000102b0:
                return false;
            default:
                return true;
        }
    }

    /** Reply payload for the instrument's time synchronisation request (0x00010450). */
    public static String queryTimeReply() {
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        long utc = now;
        long local = utc + zone.getOffset(now);
        SimpleDateFormat formatter = new SimpleDateFormat("dd.MM.yyyy HH:mm:ss:SSS", Locale.US);
        formatter.setTimeZone(zone);
        JSONObject json = new JSONObject();
        try {
            json.put("time", utc);
            json.put("currentTime", local);
            json.put("currentTimeZone", zone.getID());
            json.put("dateTime", formatter.format(new Date(now)));
        } catch (Exception ignored) {
            // org.json never throws for these primitive types.
        }
        return json.toString();
    }

    /** Serial-number check result; the EasyConn SDK expects {@code client_set = easy_conn}. */
    public static String serialResult(String sn) {
        JSONObject json = new JSONObject();
        try {
            json.put("isOk", true);
            json.put("errCode", 0);
            json.put("errMsg", "");
            json.put("id", sn == null ? "" : sn);
            json.put("client_set", "easy_conn");
        } catch (Exception ignored) {
        }
        return json.toString();
    }

    /**
     * Media capture configuration requested by the instrument.
     *
     * <p>The body carries width/height as little-endian 16-bit values, an optional frame rate and
     * an optional encoder field. The reply repeats the encoder, the aligned width and height and
     * an optional extension flag.
     */
    public record CaptureConfiguration(int width, int height, int fps, int encoder, Integer extensionFlag) {
        public int alignedWidth() { return width & ~1; }

        public int alignedHeight() { return height % 2 == 0 ? height : height + 1; }

        public byte[] replyPayload() {
            int extension = extensionFlag == null ? 0 : extensionFlag;
            ByteBuffer buffer = ByteBuffer.allocate(extensionFlag == null ? 8 : 9).order(ByteOrder.LITTLE_ENDIAN);
            buffer.putInt(encoder);
            buffer.putShort((short) alignedWidth());
            buffer.putShort((short) alignedHeight());
            if (extensionFlag != null) buffer.put((byte) extension);
            return buffer.array();
        }
    }

    /**
     * Parses the instrument's capture configuration.
     *
     * @param body         raw payload of the command 16 frame
     * @param keepExtension whether the extension flag byte must be echoed (EasyConn / standard
     *                      variants echo it, the Honda variants drop it)
     */
    public static CaptureConfiguration captureConfiguration(byte[] body, boolean keepExtension) {
        if (body == null || body.length < 4) {
            throw new IllegalArgumentException("仪表媒体配置缺少完整尺寸");
        }
        ByteBuffer buffer = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        int width = buffer.getShort() & 0xffff;
        int height = buffer.getShort() & 0xffff;
        if (width < 240 || width > 1920 || height < 240 || height > 1080) {
            throw new IllegalArgumentException("仪表媒体尺寸超出安全范围：" + width + "×" + height);
        }
        Integer reportedFPS = body.length >= 8 ? Integer.valueOf(buffer.getInt()) : null;
        int fps = reportedFPS != null && reportedFPS >= 1 && reportedFPS <= 60 ? reportedFPS
                : (width == 800 && height == 386 ? 25 : 30);
        int encoder = body.length >= 12 ? buffer.getInt() : 2;
        if (encoder == 0) encoder = 2;
        Integer extensionFlag = keepExtension && body.length >= 30 ? Integer.valueOf(body[29] & 0xff) : null;
        return new CaptureConfiguration(width, height, fps, encoder, extensionFlag);
    }

    /** Encodes a control frame with an empty payload. */
    public static byte[] control(int command) {
        byte[] body = new byte[0];
        int size = 16 + body.length;
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(command);
        buffer.putInt(size);
        buffer.putInt(command ^ size);
        buffer.putInt(0);
        buffer.put(body);
        return buffer.array();
    }

    /** Encodes a control frame carrying a UTF-8 JSON payload. */
    public static byte[] control(int command, String json) {
        byte[] body = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
        int size = 16 + body.length;
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(command);
        buffer.putInt(size);
        buffer.putInt(command ^ size);
        buffer.putInt(0);
        buffer.put(body);
        return buffer.array();
    }
}
