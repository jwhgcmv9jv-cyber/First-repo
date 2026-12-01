package ru.school.nextlesson;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Calendar;

/** Виджет «Следующий урок». Перерисовывается в момент начала/конца каждого урока. */
public class NextLessonWidget extends AppWidgetProvider {

    static final String ACTION_TICK = "ru.school.nextlesson.TICK";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        updateAll(ctx);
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
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(ctx));
    }

    /** Обновить все экземпляры виджета и запланировать следующее обновление. */
    public static void updateAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, NextLessonWidget.class));
        if (ids == null || ids.length == 0) return;

        Calendar now = Calendar.getInstance();
        Schedule sch = Schedule.load(ctx);
        Schedule.Status st = sch.statusAt(now);
        RemoteViews v = build(ctx, sch, st, now);
        mgr.updateAppWidget(ids, v);

        if (!sch.isEmpty()) scheduleTick(ctx, now, st);
    }

    private static RemoteViews build(Context ctx, Schedule sch, Schedule.Status st, Calendar now) {
        RemoteViews v = new RemoteViews(ctx.getPackageName(), R.layout.widget);

        Intent open = new Intent(ctx, MainActivity.class);
        v.setOnClickPendingIntent(R.id.root,
                PendingIntent.getActivity(ctx, 0, open, immutable(PendingIntent.FLAG_UPDATE_CURRENT)));

        if (sch.isEmpty()) {
            v.setTextViewText(R.id.label, "Расписание не загружено");
            v.setTextViewText(R.id.lesson, "Нажмите, чтобы добавить");
            v.setViewVisibility(R.id.extra, View.GONE);
            return v;
        }

        Schedule.Lesson n = st.next;
        String when = Schedule.dayLabel(now, n, st.minutesToNext);
        String label = "Следующий · " + when + " " + Schedule.time(n.start) + "–" + Schedule.time(n.end);
        if (st.minutesToNext < 60) label = "Следующий · через " + st.minutesToNext + " мин, в " + Schedule.time(n.start);
        v.setTextViewText(R.id.label, label);
        v.setTextViewText(R.id.lesson, n.name);

        if (st.current != null) {
            v.setTextViewText(R.id.extra, "Сейчас: " + st.current.name + " до " + Schedule.time(st.current.end));
            v.setViewVisibility(R.id.extra, View.VISIBLE);
        } else {
            v.setViewVisibility(R.id.extra, View.GONE);
        }
        return v;
    }

    /**
     * Будильник на ближайшую границу урока. Если до следующего урока меньше часа,
     * обновляемся каждую минуту, чтобы счётчик «через N мин» был точным.
     * Тип RTC (не будит телефон): при выключенном экране обновление откладывается
     * и выполняется сразу при включении — виджет всё равно виден только тогда.
     */
    private static void scheduleTick(Context ctx, Calendar now, Schedule.Status st) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        int minutes = st.minutesToNext <= 60 ? 1 : st.minutesToChange;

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

    private static int immutable(int flags) {
        return Build.VERSION.SDK_INT >= 23 ? flags | PendingIntent.FLAG_IMMUTABLE : flags;
    }
}
