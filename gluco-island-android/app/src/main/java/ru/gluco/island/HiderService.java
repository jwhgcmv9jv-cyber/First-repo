package ru.gluco.island;

import android.app.Notification;
import android.app.NotificationManager;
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
    // Откладываем ненадолго и повторяем при каждом обновлении: если выключить
    // скрытие или удалить приложение, уведомления вернутся сами не позже чем через 30 мин.
    private static final long SNOOZE_MS = 30L * 60 * 1000;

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
        if (!isQuietStatus(sbn)) return;            // тревоги и всё прочее не трогаем

        String how;
        try {
            snoozeNotification(sbn.getKey(), SNOOZE_MS);
            how = stillVisible(sbn.getKey()) ? "FAIL" : "скрыто";
        } catch (RuntimeException e) {
            how = "FAIL";
        }
        Store.prefs(this).edit()
                .putString(j ? Store.K_HIDE_J : Store.K_HIDE_G, pkg + "|" + how)
                .apply();
    }

    /**
     * Только постоянное тихое уведомление со значением. Никогда не трогаем
     * тревоги (низкий/высокий сахар, потеря сенсора): категория ALARM/CALL,
     * полноэкранный интент, звук/вибрация или канал важности HIGH и выше.
     * Удаление (cancel) не используется вовсе — только временное откладывание.
     */
    private boolean isQuietStatus(StatusBarNotification sbn) {
        if (!sbn.isOngoing()) return false;
        Notification n = sbn.getNotification();
        if (n == null) return false;
        if (Notification.CATEGORY_ALARM.equals(n.category)
                || Notification.CATEGORY_CALL.equals(n.category)
                || Notification.CATEGORY_REMINDER.equals(n.category)) return false;
        if (n.fullScreenIntent != null) return false;
        if (n.sound != null || n.vibrate != null) return false;
        try {
            Ranking rk = new Ranking();
            if (getCurrentRanking().getRanking(sbn.getKey(), rk)
                    && rk.getImportance() >= NotificationManager.IMPORTANCE_HIGH) return false;
        } catch (RuntimeException e) {
            return false;                           // не уверены — не трогаем
        }
        return true;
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
