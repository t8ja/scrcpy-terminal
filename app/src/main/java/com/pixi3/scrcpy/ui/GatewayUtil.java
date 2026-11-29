package com.pixi3.scrcpy.ui;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.wifi.WifiManager;

import java.util.Locale;

/**
 * Reads the Wi-Fi DHCP default gateway IP — when the Pixi 3 connects to the S10's
 * mobile hotspot, the gateway IP is always the S10 host IP even if Android randomizes the subnet.
 */
public final class GatewayUtil {

    private GatewayUtil() {}

    public static String detectWifiGateway(Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return null;
            DhcpInfo dhcp = wm.getDhcpInfo();
            if (dhcp == null || dhcp.gateway == 0) return null;
            return formatLittleEndianIpv4(dhcp.gateway);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String formatLittleEndianIpv4(int ip) {
        return String.format(
                Locale.US,
                "%d.%d.%d.%d",
                (ip & 0xFF),
                ((ip >>> 8) & 0xFF),
                ((ip >>> 16) & 0xFF),
                ((ip >>> 24) & 0xFF)
        );
    }
}
