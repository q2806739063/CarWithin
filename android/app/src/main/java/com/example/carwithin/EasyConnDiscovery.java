package com.example.carwithin;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Finds EasyConn instruments on the current Wi-Fi network.
 *
 * <p>The instrument advertises itself with the {@code _EasyConn._tcp.} mDNS service and a
 * {@code packagename} TXT record, exactly like the iOS implementation in
 * {@code App/EasyConnDiscovery.swift}. When no mDNS answer arrives the caller falls back to the
 * gateway address, which is where EasyConn instruments place themselves.
 */
final class EasyConnDiscovery {
    private EasyConnDiscovery() {}

    /** A resolved EasyConn endpoint together with the local address used for the session. */
    record Endpoint(InetAddress address, int port, String packageName, Inet4Address localAddress) {}

    /**
     * Resolves the EasyConn service.
     *
     * @param expectedAddress optional address the caller already knows; used to pick the right
     *                         instrument when several are on the same network
     */
    static Endpoint find(Context context, String expectedAddress, int timeoutMillis) {
        NsdManager manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) return null;
        final CountDownLatch latch = new CountDownLatch(1);
        final Endpoint[] result = new Endpoint[1];
        NsdManager.ResolveListener resolveListener = new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo info, int errorCode) { latch.countDown(); }
            @Override public void onServiceResolved(NsdServiceInfo info) {
                InetAddress address = hostAddress(info);
                if (address == null) { latch.countDown(); return; }
                String host = address.getHostAddress();
                if (expectedAddress != null && !expectedAddress.isEmpty() && !expectedAddress.equals(host)) {
                    latch.countDown();
                    return;
                }
                String packageName = txt(info, "packagename");
                if (packageName == null || packageName.isEmpty()) { latch.countDown(); return; }
                result[0] = new Endpoint(address, info.getPort(), packageName, localAddress(context));
                latch.countDown();
            }
        };
        NsdManager.DiscoveryListener discoveryListener = new NsdManager.DiscoveryListener() {
            @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) { latch.countDown(); }
            @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) { latch.countDown(); }
            @Override public void onDiscoveryStarted(String serviceType) { }
            @Override public void onDiscoveryStopped(String serviceType) { }
            @Override public void onServiceFound(NsdServiceInfo info) {
                if (info.getServiceType() != null
                        && info.getServiceType().contains("_EasyConn.")) {
                    manager.resolveService(info, resolveListener);
                }
            }
            @Override public void onServiceLost(NsdServiceInfo info) { }
        };
        try {
            manager.discoverServices("_EasyConn._tcp.", NsdManager.PROTOCOL_DNS_SD, discoveryListener);
            latch.await(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            // Fall back to the gateway address below.
        } finally {
            try { manager.stopServiceDiscovery(discoveryListener); } catch (Exception ignored) { }
        }
        return result[0];
    }

    private static InetAddress hostAddress(NsdServiceInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            InetAddress address = info.getHostAddresses().isEmpty() ? null : info.getHostAddresses().get(0);
            if (address instanceof Inet4Address) return address;
        }
        @SuppressWarnings("deprecation")
        InetAddress legacy = info.getHost();
        return legacy instanceof Inet4Address ? legacy : null;
    }

    private static String txt(NsdServiceInfo info, String key) {
        byte[] value = info.getAttributes().get(key);
        return value == null ? null : new String(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * The local IPv4 address of the current Wi-Fi network.
     *
     * <p>EasyConn instruments act as the Wi-Fi access point, so the phone joins the instrument's
     * hotspot and the instrument itself sits at the gateway address.
     */
    static Inet4Address localAddress(Context context) {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                int ip = wifi.getConnectionInfo().getIpAddress();
                if (ip != 0) {
                    Inet4Address address = InetAddress.getByAddress(new byte[] {
                            (byte) (ip & 0xff), (byte) ((ip >> 8) & 0xff),
                            (byte) ((ip >> 16) & 0xff), (byte) ((ip >> 24) & 0xff) });
                    if (!address.isLoopbackAddress()) return address;
                }
            }
        } catch (Exception ignored) { }
        for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (InetAddress address : Collections.list(network.getInetAddresses())) {
                if (address instanceof Inet4Address && !address.isLoopbackAddress()) return (Inet4Address) address;
            }
        }
        return null;
    }

    /** The gateway address of the current network; EasyConn instruments place themselves there. */
    static Inet4Address gatewayAddress(Context context) {
        Inet4Address local = localAddress(context);
        if (local == null) return null;
        byte[] bytes = local.getAddress();
        bytes[3] = 1;
        try {
            return (Inet4Address) InetAddress.getByAddress(bytes);
        } catch (Exception e) {
            return null;
        }
    }

    /** All local IPv4 addresses, used for diagnostics. */
    static List<String> localAddresses(Context context) {
        List<String> result = new ArrayList<>();
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        result.add(address.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) { }
        return result;
    }
}
