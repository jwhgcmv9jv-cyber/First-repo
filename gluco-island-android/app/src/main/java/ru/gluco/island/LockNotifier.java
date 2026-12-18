package ru.gluco.island;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.widget.RemoteViews;

import java.lang.reflect.Method;

/**
 * Постоянное уведомление службы, рассчитанное на экран блокировки и AOD:
 *  - значок в строке состояния — это само число глюкозы (видно на блокировке и AOD);
 *  - карточка на экране блокировки: крупное цветное значение + цветная стрелка;
 *  - видимость PUBLIC — показывается полностью даже на защищённой блокировке;
 *  - на Android 16+ запрашивается «Live Update» (на One UI 8 — Now Bar), если система позволит.
 * Окна-оверлеи сторонних приложений Android на экране блокировки не показывает,
 * поэтому на блокировке «остров» заменяет это уведомление.
 */
final class LockNotifier {
    static final String CHANNEL = "glucose_live";
    private static final String OLD_CHANNEL = "island";

    static void createChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.deleteNotificationChannel(OLD_CHANNEL);
        // DEFAULT, но без звука и вибрации: «беззвучные» (LOW) уведомления One UI
        // по умолчанию прячет с экрана блокировки.
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Глюкоза на экране блокировки",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.enableLights(false);
        ch.setShowBadge(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(ch);
    }

    /**
     * @param value  «6.4» или «––»
     * @param arrow  символ стрелки для текста (может быть пустым)
     * @param deg    угол стрелки, NaN — стрелки нет
     */
    static Notification build(Context c, boolean have, String value, String unit, String arrow,
                              float deg, boolean twin, int color, String sub, long time) {
        PendingIntent pi = PendingIntent.getActivity(c, 0,
                new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(have ? Icon.createWithBitmap(valueIcon(value))
                        : Icon.createWithResource(c, android.R.drawable.ic_menu_compass))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(pi)
                .setColor(color);
        if (have && time > 0) {
            b.setWhen(time).setShowWhen(true);       // «5 мин» система обновляет сама
        } else {
            b.setShowWhen(false);
        }

        String title = have ? value + " " + arrow : "Нет данных";
        if (Build.VERSION.SDK_INT >= 36) {
            // Live Update: только стандартный вид (без своей разметки), иначе система не повысит.
            b.setContentTitle(title.trim()).setContentText(unit + (sub.isEmpty() ? "" : " · " + sub));
            call(b, "setRequestPromotedOngoing", boolean.class, true);
            call(b, "setShortCriticalText", String.class, (value + " " + arrow).trim());
        } else {
            RemoteViews rv = new RemoteViews(c.getPackageName(), R.layout.notif_glucose);
            rv.setTextViewText(R.id.n_value, value);
            rv.setTextColor(R.id.n_value, color);
            rv.setTextViewText(R.id.n_unit, unit);
            rv.setTextViewText(R.id.n_sub, sub);
            if (!Float.isNaN(deg)) {
                rv.setImageViewBitmap(R.id.n_arrow, arrowBitmap(c, deg, twin, color));
                rv.setViewVisibility(R.id.n_arrow, android.view.View.VISIBLE);
            } else {
                rv.setViewVisibility(R.id.n_arrow, android.view.View.GONE);
            }
            b.setContentTitle(title.trim())
             .setContentText(unit + (sub.isEmpty() ? "" : " · " + sub))
             .setStyle(new Notification.DecoratedCustomViewStyle())
             .setCustomContentView(rv);
        }
        return b.build();
    }

    /** Значок строки состояния: число, вписанное в квадрат (система красит его в белый). */
    private static Bitmap valueIcon(String value) {
        int s = 96;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(s);
        float w = p.measureText(value);
        if (w > s) p.setTextSize(s * s / w);
        Paint.FontMetrics fm = p.getFontMetrics();
        float y = s / 2f - (fm.ascent + fm.descent) / 2f;
        cv.drawText(value, s / 2f, y, p);
        return bm;
    }

    private static Bitmap arrowBitmap(Context c, float deg, boolean twin, int color) {
        int s = Math.round(34 * c.getResources().getDisplayMetrics().density);
        ArrowView v = new ArrowView(c);
        v.set(true, deg, twin, color);
        v.layout(0, 0, s, s);
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(bm));
        return bm;
    }

    private static void call(Object o, String name, Class<?> type, Object arg) {
        try {
            Method m = o.getClass().getMethod(name, type);
            m.invoke(o, arg);
        } catch (Exception ignored) {
            // На этой версии Android метода нет — обычное уведомление.
        }
    }

    private LockNotifier() {}
}
