package ru.school.nextlesson;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.widget.RemoteViews;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Основной виджет: сверху дни недели с количеством уроков, ниже уроки дня,
 * текущий урок выделен. Здесь же общая логика обновления для плитки экрана блокировки.
 */
public class NextLessonWidget extends AppWidgetProvider {

    static final String ACTION_TICK = "ru.school.nextlesson.TICK";

    private static final int WHITE = 0xFFFFFFFF;
    private static final int TEXT = 0xE6FFFFFF;
    private static final int DIM = 0x66FFFFFF;
    private static final int ACCENT_TEXT = 0xFF8FD3FF;

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        updateAll(ctx);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr, int id, Bundle opts) {
        updateAll(ctx); // размер изменился — пересчитать, сколько строк помещается
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        String a = intent.getAction();
        if (ACTION_TICK.equals(a)
                || Intent.ACTION_BOOT_COMPLETED.equals(a)
                || Intent.ACTION_TIME_CHANGED.equals(a)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            updateAll(ctx);
        } else {
            super.onReceive(ctx, intent);
        }
    }

    @Override
    public void onDisabled(Context ctx) {
        cancelIfUnused(ctx);
    }

    static void cancelIfUnused(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        if (ids(ctx, mgr, NextLessonWidget.class).length > 0
                || ids(ctx, mgr, LockTileWidget.class).length > 0) return;
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(ctx));
    }

    private static int[] ids(Context ctx, AppWidgetManager mgr, Class<?> cls) {
        int[] r = mgr.getAppWidgetIds(new ComponentName(ctx, cls));
        return r == null ? new int[0] : r;
    }

    /** Обновить все виджеты и плитки и запланировать следующее обновление. */
    public static void updateAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] main = ids(ctx, mgr, NextLessonWidget.class);
        int[] tiles = ids(ctx, mgr, LockTileWidget.class);
        if (main.length == 0 && tiles.length == 0) return;

        Calendar now = Calendar.getInstance();
        Schedule sch = Schedule.load(ctx);
        Schedule.Status st = sch.statusAt(now);

        for (int id : main) mgr.updateAppWidget(id, buildMain(ctx, sch, st, now, rowsFor(mgr, id)));
        if (tiles.length > 0) mgr.updateAppWidget(tiles, buildTile(ctx, sch, st, now));

        if (!sch.isEmpty()) scheduleTick(ctx, now, st);
    }

    /** Сколько строк уроков помещается по высоте виджета. */
    private static int rowsFor(AppWidgetManager mgr, int id) {
        Bundle o = mgr.getAppWidgetOptions(id);
        int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
        if (h <= 0) h = 110;
        // отступы 14dp + дни 30dp + подпись 22dp, строка ≈ 21dp
        return Math.max(1, (h - 66) / 21);
    }

    private static PendingIntent openApp(Context ctx) {
        return PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class),
                immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    // ---------- основной виджет ----------

    private static final int[] DAY_IDS = {R.id.d0, R.id.d1, R.id.d2, R.id.d3, R.id.d4, R.id.d5, R.id.d6};

    private static RemoteViews buildMain(Context ctx, Schedule sch, Schedule.Status st, Calendar now, int rows) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        v.setOnClickPendingIntent(R.id.root, openApp(ctx));
        v.removeAllViews(R.id.list);

        int nowW = Schedule.weekMinute(now), today = nowW / 1440, nowMin = nowW % 1440;
        int shown = sch.isEmpty() ? today : sch.dayToShow(now, st);

        // Дни недели с количеством уроков
        int[] counts = sch.countsPerDay();
        for (int d = 0; d < 7; d++) {
            String n = counts[d] == 0 ? "–" : String.valueOf(counts[d]);
            SpannableString s = new SpannableString(Schedule.DAY_SHORT[d] + "\n" + n);
            int p = Schedule.DAY_SHORT[d].length() + 1;
            s.setSpan(new RelativeSizeSpan(1.3f), p, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(Typeface.BOLD), p, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            v.setTextViewText(DAY_IDS[d], s);
            int bg = d == today ? R.drawable.chip_today : d == shown ? R.drawable.chip_shown : 0;
            v.setInt(DAY_IDS[d], "setBackgroundResource", bg);
            v.setTextColor(DAY_IDS[d], d == today ? WHITE : counts[d] == 0 ? DIM : TEXT);
        }

        if (sch.isEmpty()) {
            v.setTextViewText(R.id.label, "Расписание не загружено — нажмите, чтобы добавить");
            return v;
        }

        Schedule.Lesson cur = st.current, next = st.next;
        String when = Schedule.dayLabel(now, next, st.minutesToNext);
        boolean nextToday = "сегодня".equals(when);
        List<Schedule.Lesson> day = sch.forDay(shown);

        // Подпись над списком
        String label;
        if (cur != null && rows <= 1) {
            label = "Сейчас до " + Schedule.time(cur.end) + " · далее " + Schedule.time(next.start) + " " + next.name;
        } else if (cur != null) {
            label = "Идёт урок, до " + Schedule.time(cur.end) + " (ещё " + (cur.end - nowMin) + " мин)";
        } else if (nextToday) {
            label = st.minutesToNext <= 60
                    ? "Следующий через " + st.minutesToNext + " мин, в " + Schedule.time(next.start)
                    : "Следующий в " + Schedule.time(next.start);
        } else {
            label = "Следующий: " + when + " в " + Schedule.time(next.start);
            if (shown != next.day) label += " · " + next.name;
        }
        if (cur != null && rows > 1 && !day.contains(next)) {
            label += " · потом " + when + " " + next.name;
        }
        v.setTextViewText(R.id.label, label);

        // Какие уроки показать: окно вокруг текущего / следующего
        Schedule.Lesson anchorL = cur != null ? cur : next;
        int anchor = Math.max(0, day.indexOf(anchorL));
        if (rows <= 1) {
            // одна строка: показываем текущий урок, а если его нет — следующий
            anchor = Math.max(0, day.indexOf(cur != null ? cur : next));
        }
        int start = anchor - (rows >= 3 ? 1 : 0);
        start = Math.min(start, day.size() - rows);
        start = Math.max(0, start);
        int end = Math.min(day.size(), start + rows);

        for (int i = start; i < end; i++) {
            Schedule.Lesson l = day.get(i);
            RemoteViews r = new RemoteViews(ctx.getPackageName(), R.layout.widget_row);
            r.setTextViewText(R.id.row_time, Schedule.time(l.start));
            boolean past = shown == today && l.end <= nowMin;
            if (l == cur) {
                r.setInt(R.id.row, "setBackgroundResource", R.drawable.row_current);
                r.setTextColor(R.id.row_time, WHITE);
                r.setTextColor(R.id.row_name, WHITE);
                r.setTextViewText(R.id.row_name, bold(l.name));
            } else if (l == next) {
                r.setTextColor(R.id.row_time, ACCENT_TEXT);
                r.setTextColor(R.id.row_name, ACCENT_TEXT);
                r.setTextViewText(R.id.row_name, bold("▸ " + l.name));
            } else {
                int c = past ? DIM : TEXT;
                r.setTextColor(R.id.row_time, c);
                r.setTextColor(R.id.row_name, c);
                r.setTextViewText(R.id.row_name, l.name);
            }
            v.addView(R.id.list, r);
        }
        return v;
    }

    private static CharSequence bold(String s) {
        SpannableString sp = new SpannableString(s);
        sp.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    // ---------- плитка для экрана блокировки ----------

    private static RemoteViews buildTile(Context ctx, Schedule sch, Schedule.Status st, Calendar now) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.lock_tile);
        v.setOnClickPendingIntent(android.R.id.background, openApp(ctx));
        if (sch.isEmpty()) {
            v.setTextViewText(R.id.tile_time, "Уроки");
            v.setTextViewText(R.id.tile_name, "нет расписания");
            return v;
        }
        Schedule.Lesson n = st.next;
        String when = Schedule.dayLabel(now, n, st.minutesToNext);
        String time;
        if ("сегодня".equals(when)) {
            time = st.minutesToNext <= 60 ? "через " + st.minutesToNext + " мин" : Schedule.time(n.start);
        } else if ("завтра".equals(when)) {
            time = "завтра " + Schedule.time(n.start);
        } else {
            time = Schedule.DAY_SHORT[n.day].toLowerCase(Locale.ROOT) + " " + Schedule.time(n.start);
        }
        v.setTextViewText(R.id.tile_time, time);
        v.setTextViewText(R.id.tile_name, n.name);
        return v;
    }

    // ---------- расписание обновлений ----------

    /**
     * Будильник на ближайшую границу урока. Если до следующего урока меньше часа
     * или идёт урок, обновляемся каждую минуту, чтобы счётчики минут были точными.
     * Тип RTC (не будит телефон): при выключенном экране обновление откладывается
     * и выполняется сразу при включении — виджет всё равно виден только тогда.
     */
    private static void scheduleTick(Context ctx, Calendar now, Schedule.Status st) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        int minutes = (st.minutesToNext <= 60 || st.current != null) ? 1 : st.minutesToChange;

        Calendar t = (Calendar) now.clone();
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        t.add(Calendar.MINUTE, Math.max(1, minutes));
        long at = t.getTimeInMillis();

        PendingIntent pi = tickIntent(ctx);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (Build.VERSION.SDK_INT >= 23) {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi);
        } else {
            am.setExact(AlarmManager.RTC, at, pi);
        }
    }

    private static PendingIntent tickIntent(Context ctx) {
        Intent i = new Intent(ctx, NextLessonWidget.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(ctx, 1, i, immutable(PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static int immutable(int flags) {
        return Build.VERSION.SDK_INT >= 23 ? flags | PendingIntent.FLAG_IMMUTABLE : flags;
    }
}
