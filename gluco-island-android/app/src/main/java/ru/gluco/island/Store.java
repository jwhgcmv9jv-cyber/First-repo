package ru.gluco.island;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

/** Хранилище последнего значения и настроек. Глюкоза хранится в мг/дл. */
final class Store {
    static final String PREFS = "gluco";

    static final String K_MGDL = "mgdl";
    static final String K_TIME = "time";
    static final String K_SLOPE = "slope_name";
    static final String K_PREV_MGDL = "prev_mgdl";
    static final String K_PREV_TIME = "prev_time";

    static final String K_GDH_RATE = "gdh_rate";
    static final String K_GDH_MGDL = "gdh_mgdl";
    static final String K_GDH_TIME = "gdh_time";
    static final String K_HIDE = "hide_notifications";
    static final String K_HIDE_J = "hide_status_juggluco";
    static final String K_HIDE_G = "hide_status_gdh";

    static final String K_ENABLED = "enabled";
    static final String K_MMOL = "mmol";
    static final String K_LOW = "low_mgdl";
    static final String K_HIGH = "high_mgdl";
    static final String K_Y = "offset_y";
    static final String K_GAP = "camera_gap";

    static final String K_H = "pill_height";       // высота капсулы, dp
    static final String K_SCALE = "text_scale";    // размер текста и стрелок, %
    static final String K_PAD = "pill_padding";    // поля по краям капсулы, dp
    static final String K_EW = "expanded_width";   // ширина развёрнутого острова, dp
    static final String[] SIZE_KEYS = {K_H, K_SCALE, K_PAD, K_EW};

    static final double MMOL = 18.0182;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean mmol(Context c) { return prefs(c).getBoolean(K_MMOL, true); }
    static int low(Context c) { return prefs(c).getInt(K_LOW, 70); }
    static int high(Context c) { return prefs(c).getInt(K_HIGH, 180); }
    static int offsetY(Context c) { return prefs(c).getInt(K_Y, 6); }
    static int cameraGap(Context c) { return prefs(c).getInt(K_GAP, 36); }
    static int height(Context c) { return prefs(c).getInt(K_H, 32); }
    static int scale(Context c) { return prefs(c).getInt(K_SCALE, 100); }
    static int padding(Context c) { return prefs(c).getInt(K_PAD, 14); }
    static int expandedWidth(Context c) { return prefs(c).getInt(K_EW, 320); }

    static boolean enabled(Context c) { return prefs(c).getBoolean(K_ENABLED, false); }

    /** Сохранить новое измерение; предыдущее сдвигается для расчёта дельты. */
    static void saveReading(Context c, double mgdl, long time, String slopeName) {
        SharedPreferences p = prefs(c);
        long oldTime = p.getLong(K_TIME, 0);
        // Один и тот же замер может прийти дважды (xDrip и Glucodata broadcast) с разницей
        // в доли секунды — считаем его одним, чтобы не портить дельту.
        boolean same = oldTime > 0 && Math.abs(time - oldTime) < 30_000L;
        if (oldTime > 0 && time < oldTime - 30_000L) return;   // старое значение
        if (same && time == oldTime && (float) mgdl == p.getFloat(K_MGDL, 0f)) return;
        SharedPreferences.Editor e = p.edit();
        if (oldTime > 0 && !same) {
            e.putFloat(K_PREV_MGDL, p.getFloat(K_MGDL, 0f));
            e.putLong(K_PREV_TIME, oldTime);
        }
        e.putFloat(K_MGDL, (float) mgdl);
        e.putLong(K_TIME, same ? Math.min(time, oldTime) : time);
        if (slopeName != null && !slopeName.isEmpty()) e.putString(K_SLOPE, slopeName);
        else if (!same) e.putString(K_SLOPE, "");
        e.apply();
    }

    /** Название наклона в стиле xDrip по скорости изменения (мг/дл в минуту). */
    static String slopeFromRate(float rate) {
        if (Float.isNaN(rate)) return "";
        if (rate >= 3f) return "DoubleUp";
        if (rate >= 2f) return "SingleUp";
        if (rate >= 1f) return "FortyFiveUp";
        if (rate > -1f) return "Flat";
        if (rate > -2f) return "FortyFiveDown";
        if (rate > -3f) return "SingleDown";
        return "DoubleDown";
    }

    static String format(Context c, double mgdl) {
        if (mmol(c)) return String.format(java.util.Locale.US, "%.1f", mgdl / MMOL);
        return String.valueOf(Math.round(mgdl));
    }

    static String formatDelta(Context c, double dMgdl) {
        String sign = dMgdl >= 0 ? "+" : "−";
        double a = Math.abs(dMgdl);
        if (mmol(c)) return sign + String.format(java.util.Locale.US, "%.1f", a / MMOL);
        return sign + Math.round(a);
    }

    static String unit(Context c) { return mmol(c) ? "ммоль/л" : "мг/дл"; }

    /** Стрелка тренда по названию наклона в формате xDrip. */
    static String arrow(String slope) {
        if (slope == null) return "";
        switch (slope) {
            case "DoubleUp": return "⇈";
            case "SingleUp": return "↑";
            case "FortyFiveUp": return "↗";
            case "Flat": return "→";
            case "FortyFiveDown": return "↘";
            case "SingleDown": return "↓";
            case "DoubleDown": return "⇊";
            default: return "";
        }
    }

    /** Угол стрелки по наклону xDrip (запасной вариант, если нет данных GDH). */
    static float slopeDegrees(String slope) {
        if (slope == null) return Float.NaN;
        switch (slope) {
            case "DoubleUp": case "SingleUp": return 90f;
            case "FortyFiveUp": return 45f;
            case "Flat": return 0f;
            case "FortyFiveDown": return -45f;
            case "SingleDown": case "DoubleDown": return -90f;
            default: return Float.NaN;
        }
    }

    /** Угол как в GlucoDataHandler: rate ограничен ±2 и линейно переводится в ±90°. */
    static float rateDegrees(float rate) {
        return Math.max(-2f, Math.min(2f, rate)) / 2f * 90f;
    }

    static int color(Context c, double mgdl, boolean stale) {
        if (stale) return Color.rgb(140, 140, 140);
        if (mgdl < low(c)) return Color.rgb(255, 69, 58);     // низкий
        if (mgdl > high(c)) return Color.rgb(255, 176, 32);   // высокий
        return Color.rgb(48, 209, 88);                        // в диапазоне
    }

    private Store() {}
}
