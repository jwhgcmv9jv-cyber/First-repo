package ru.gluco.island;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Принимает broadcast «glucodata.Minute» от GlucoDataHandler или напрямую от JugglucoNG
 * (там: Настройки → «Glucodata broadcast» → отметить «Глюко‑остров»):
 * Rate (тренд), mgdl, Time. В GDH: Настройки → Передача данных →
 * «Glucodata broadcast» → выбрать «Глюко‑остров».
 */
public class GdhReceiver extends BroadcastReceiver {
    static final String ACTION = "glucodata.Minute";

    @Override
    public void onReceive(Context c, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        Bundle b = intent.getExtras();
        if (b == null) return;
        float rate = num(b.get("glucodata.Minute.Rate"), Float.NaN);
        float mgdl = num(b.get("glucodata.Minute.mgdl"), 0f);
        long time = (long) num(b.get("glucodata.Minute.Time"), System.currentTimeMillis());
        Store.prefs(c).edit()
                .putFloat(Store.K_GDH_RATE, rate)
                .putFloat(Store.K_GDH_MGDL, mgdl)
                .putLong(Store.K_GDH_TIME, time)
                .apply();
        // Значение тоже принимаем отсюда: какая рассылка пришла первой (xDrip или Glucodata,
        // от JugglucoNG напрямую или через GDH), та и обновляет остров — без ожидания второй.
        if (mgdl > 0) Store.saveReading(c, mgdl, time, Store.slopeFromRate(rate));
        if (Store.enabled(c) && !IslandService.running) IslandService.start(c);
    }

    private static float num(Object o, float def) {
        if (o instanceof Number) return ((Number) o).floatValue();
        if (o instanceof String) {
            try { return Float.parseFloat((String) o); } catch (NumberFormatException ignored) {}
        }
        return def;
    }
}
