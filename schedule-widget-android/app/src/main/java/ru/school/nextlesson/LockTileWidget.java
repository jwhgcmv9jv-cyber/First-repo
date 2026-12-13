package ru.school.nextlesson;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.os.Bundle;

/** Маленькая плитка «следующий урок» — для экрана блокировки Samsung (и рабочего стола). */
public class LockTileWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        NextLessonWidget.updateAll(ctx);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr, int id, Bundle opts) {
        NextLessonWidget.updateAll(ctx);
    }

    @Override
    public void onDisabled(Context ctx) {
        NextLessonWidget.cancelIfUnused(ctx);
    }
}
