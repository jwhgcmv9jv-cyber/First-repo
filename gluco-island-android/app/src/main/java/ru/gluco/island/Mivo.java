package ru.gluco.island;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * Связка с Mivo+ (com.autovpn.switcher.me): пока VPN включён, Mivo рисует один общий
 * островок (сахар слева от камеры, VPN справа), а наш прячется.
 */
final class Mivo {
    static final String PKG = "com.autovpn.switcher.me";
    static final String ACTION_GLUCOSE = "com.autovpn.switcher.GLUCOSE";
    static final String ACTION_STATE = "com.autovpn.switcher.ISLAND_STATE";

    private static String lastSent = "";

    /** Отправить значение в Mivo+, только если оно изменилось. */
    static void send(Context c, String value, String unit, String trend, long time, int color,
                     float mgdl, float degrees, String delta) {
        int low = Store.low(c), high = Store.high(c);
        // По нажатию на плитку глюкозы Mivo откроет JugglucoNG (если не найден — нас).
        String open = IslandService.jugglucoPackage(c);
        if (open == null) open = c.getPackageName();
        String key = value + unit + trend + time + color + open
                + mgdl + degrees + delta + low + high;
        if (key.equals(lastSent)) return;
        lastSent = key;
        Intent i = new Intent(ACTION_GLUCOSE)
                .setPackage(PKG)                 // явно — доходит и до «спящего» Mivo
                .putExtra("value", value)
                .putExtra("unit", unit)
                .putExtra("trend", trend)
                .putExtra("time", time)
                .putExtra("package", open)
                .putExtra("name", "Глюкоза")
                .putExtra("color", color)        // по нашим порогам из настроек
                .putExtra("mgdl", mgdl)          // дальше — для карточки со шкалой
                .putExtra("low", low)
                .putExtra("high", high)
                .putExtra("delta", delta);
        if (!Float.isNaN(degrees)) i.putExtra("degrees", degrees);
        try { c.sendBroadcast(i); } catch (RuntimeException ignored) {}
    }

    /** Включён ли сейчас какой-нибудь VPN (островок Mivo бывает только при VPN). */
    static boolean vpnActive(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
        } catch (RuntimeException ignored) {}
        return false;
    }

    private Mivo() {}
}
