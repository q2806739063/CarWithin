package com.example.carwithin;

/** Name families suggest a protocol; the P2P controller still verifies the full selected identity. */
public final class DeviceCatalog {
    private DeviceCatalog() {}
    public static boolean ninebotCandidate(String name) {
        return name!=null && name.matches("DIRECT-9c4h[A-Za-z0-9]{4,16}");
    }
    public static boolean zeehoCandidate(String name) {
        return name!=null && name.matches("ZEEHO-[A-Fa-f0-9]{6}");
    }
    public static boolean tailingCandidate(String name) {
        return name!=null && name.matches("TL-DASH-[A-Fa-f0-9]{6}");
    }
    /**
     * EasyConn hotspots created by QJMOTOR instruments, for example {@code QJ-1A2B3C}.
     * The instrument is the Wi-Fi access point, so the phone joins this network instead of
     * using Wi-Fi Direct.
     */
    public static boolean easyConnCandidate(String name) {
        return name!=null && name.toUpperCase(java.util.Locale.ROOT).matches("QJ-[A-Z0-9]{4,12}");
    }
    /** True when the name looks like any supported EasyConn family hotspot. */
    public static boolean easyConnHotspot(String name) {
        return easyConnCandidate(name) || (name!=null && name.toUpperCase(java.util.Locale.ROOT).matches("DIRECT-[A-Z0-9]{6,16}"));
    }
}
