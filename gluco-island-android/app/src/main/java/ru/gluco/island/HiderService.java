package ru.gluco.island;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Убирает из шторки уведомления JugglucoNG и GlucoDataHandler, раз их данные
 * уже показаны в острове.
 *
 * Ограничение Android: «постоянные» уведомления (ongoing / foreground-службы)
 * сторонний слушатель удалить не может. Тогда пробуем «отложить» (snooze);
 * если система и это не позволяет — сообщаем в настройках, что уведомление
 * надо отключить вручную (данные в остров идут через broadcast и от
 * уведомлений не зависят).
 */
public class HiderService extends NotificationListenerService {
    static volatile boolean connected = false;
    private static final long SNOOZE_MS = 365L * 24 * 3600 * 1000;

    static boolean isGdh(String pkg) {
        return pkg != null && pkg.contains("glucodatahandler");
    }

    static boolean isJuggluco(String pkg) {
        if (pkg == null || isGdh(pkg)) return false;
        String p = pkg.toLowerCase();
        return p.contains("juggluco") || p.startsWith("tk.glucodata");
    }

    @Override
    public void onListenerConnected() {
        connected = true;
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification sbn : all) handle(sbn);
        } catch (RuntimeException ignored) {}
    }

    @Override
    public void onListenerDisconnected() { connected = false; }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) { handle(sbn); }

    private void handle(final StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        boolean j = isJuggluco(pkg), g = isGdh(pkg);
        if (!j && !g) return;
        if (!Store.prefs(this).getBoolean(Store.K_HIDE, true)) return;
        if (!Store.enabled(this)) return;           // острова нет — не прячем

        String how;
        try {
            if (sbn.isClearable()) {
                cancelNotification(sbn.getKey());
                how = "убрано";
            } else {
                snoozeNotification(sbn.getKey(), SNOOZE_MS);
                how = stillVisible(sbn.getKey()) ? "FAIL" : "отложено";
            }
        } catch (RuntimeException e) {
            how = "FAIL";
        }
        Store.prefs(this).edit()
                .putString(j ? Store.K_HIDE_J : Store.K_HIDE_G, pkg + "|" + how)
                .apply();
    }

    private boolean stillVisible(String key) {
        try {
            StatusBarNotification[] a = getActiveNotifications(new String[]{key});
            return a != null && a.length > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
