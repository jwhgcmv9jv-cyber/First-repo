package ru.gluco.island;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Принимает «xDrip broadcast», который рассылает JugglucoNG (и Juggluco/xDrip+).
 * В JugglucoNG: Настройки → xDrip broadcast → выбрать «Глюко‑остров».
 */
public class GlucoseReceiver extends BroadcastReceiver {
    static final String ACTION = "com.eveningoutpost.dexdrip.BgEstimate";
    static final String X_BG = "com.eveningoutpost.dexdrip.Extras.BgEstimate";
    static final String X_SLOPE_NAME = "com.eveningoutpost.dexdrip.Extras.BgSlopeName";
    static final String X_TIME = "com.eveningoutpost.dexdrip.Extras.Time";

    @Override
    public void onReceive(Context c, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        Bundle b = intent.getExtras();
        if (b == null || !b.containsKey(X_BG)) return;
        double mgdl = b.getDouble(X_BG, 0);
        if (mgdl <= 0) return;
        long time = b.getLong(X_TIME, System.currentTimeMillis());
        String slope = b.getString(X_SLOPE_NAME);
        Store.saveReading(c, mgdl, time, slope);

        // Если «остров» включён, но служба была убита системой — пробуем поднять.
        if (Store.enabled(c) && !IslandService.running) {
            IslandService.start(c);
        }
    }
}
