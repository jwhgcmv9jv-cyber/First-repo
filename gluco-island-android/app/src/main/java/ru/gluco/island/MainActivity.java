package ru.gluco.island;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private LinearLayout col;
    private TextView status, last;
    private Button overlayBtn, notifBtn, batteryBtn, listenerBtn, accessBtn;
    private TextView gdhLine, hideStatus;
    private Switch enable;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(56), dp(20), dp(32));
        sv.addView(col);
        setContentView(sv);

        title("Глюко‑остров");
        last = label(28, Color.WHITE);
        status = label(14, Color.rgb(170, 170, 170));
        gdhLine = label(14, Color.rgb(170, 170, 170));

        section("Разрешения");
        overlayBtn = button("Разрешить показ поверх других окон", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        notifBtn = button("Разрешить уведомления", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 33)
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            }
        });
        batteryBtn = button("Не ограничивать в фоне (батарея)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName())));
                } catch (RuntimeException e) {
                    startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                }
            }
        });

        accessBtn = button("Включить нажатия на островок (Спец. возможности)",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });

        listenerBtn = button("Доступ к уведомлениям (чтобы убрать их из шторки)",
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
            }
        });

        section("Остров");
        enable = new Switch(this);
        enable.setText("Показывать остров");
        enable.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        enable.setPadding(0, dp(8), 0, dp(8));
        enable.setChecked(Store.enabled(this));
        enable.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                Store.prefs(MainActivity.this).edit().putBoolean(Store.K_ENABLED, on).apply();
                if (on) IslandService.start(MainActivity.this);
                else IslandService.stop(MainActivity.this);
            }
        });
        col.addView(enable);

        Switch mmol = new Switch(this);
        mmol.setText("Единицы: ммоль/л (выкл — мг/дл)");
        mmol.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        mmol.setPadding(0, dp(8), 0, dp(8));
        mmol.setChecked(Store.mmol(this));
        mmol.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                Store.prefs(MainActivity.this).edit().putBoolean(Store.K_MMOL, on).apply();
                recreate();
            }
        });
        col.addView(mmol);

        Switch hide = new Switch(this);
        hide.setText("Убирать уведомления JugglucoNG и GlucoDataHandler из шторки");
        hide.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        hide.setPadding(0, dp(8), 0, dp(8));
        hide.setChecked(Store.prefs(this).getBoolean(Store.K_HIDE, true));
        hide.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton c, boolean on) {
                Store.prefs(MainActivity.this).edit().putBoolean(Store.K_HIDE, on).apply();
            }
        });
        col.addView(hide);
        hideStatus = label(14, Color.rgb(255, 190, 90));

        slider("Отступ сверху", Store.K_Y, 0, 120, Store.offsetY(this), " dp");
        slider("Промежуток под камеру", Store.K_GAP, 0, 90, Store.cameraGap(this), " dp");

        section("Размеры островка");
        slider("Высота капсулы", Store.K_H, 20, 60, Store.height(this), " dp");
        slider("Размер текста и стрелок", Store.K_SCALE, 60, 160, Store.scale(this), " %");
        slider("Поля по краям", Store.K_PAD, 4, 40, Store.padding(this), " dp");
        slider("Ширина развёрнутого", Store.K_EW, 200, 420, Store.expandedWidth(this), " dp");
        button("Сбросить размеры", new View.OnClickListener() {
            @Override public void onClick(View v) {
                SharedPreferences.Editor e = Store.prefs(MainActivity.this).edit();
                for (String k : Store.SIZE_KEYS) e.remove(k);
                e.remove(Store.K_Y).remove(Store.K_GAP).apply();
                recreate();
            }
        });
        glucoseSlider("Нижняя граница", Store.K_LOW, 40, 120, Store.low(this));
        glucoseSlider("Верхняя граница", Store.K_HIGH, 120, 300, Store.high(this));

        section("Как подключить");
        label(15, Color.rgb(210, 210, 210)).setText(
                "1. Выдайте разрешения выше и включите «Показывать остров».\n"
              + "2. JugglucoNG → Настройки → включите «xDrip broadcast» и отметьте "
              + "«Глюко‑остров» — это значение слева. Быстрее всего: там же включите "
              + "«Glucodata broadcast» и тоже отметьте «Глюко‑остров» — значение и тренд "
              + "придут одним пакетом сразу с замером, без задержки на GlucoDataHandler.\n"
              + "3. GlucoDataHandler → Настройки → Передача данных (Forward values) → "
              + "«Glucodata broadcast» → отметьте «Глюко‑остров» — это стрелка справа.\n"
              + "4. Дождитесь следующего замера (1–5 мин).\n\n"
              + "Уведомления из шторки: дайте «Доступ к уведомлениям». Если кнопка в настройках "
              + "Android серая («Ограниченная настройка»): Настройки → Приложения → "
              + "Глюко‑остров → ⋮ (вверху справа) → «Разрешить ограниченные настройки», "
              + "затем повторите.\n"
              + "Постоянные уведомления работающих служб Android может не дать убрать "
              + "стороннему приложению — тогда выше появится предупреждение. В этом случае "
              + "зажмите уведомление в шторке → «Выключить уведомления» для этой категории. "
              + "Данные в остров идут не через уведомления, поэтому остров продолжит работать.\n\n"
              + "Нажатие на остров — карточка (нажать на неё — открыть JugglucoNG, смахнуть вбок или вверх — убрать). Двойное нажатие — открыть JugglucoNG. Долгое нажатие — настройки. "
              + "Чтобы нажатия работали, включите «Спец. возможности» → Установленные приложения → "
              + "Глюко‑остров. Без этого строка состояния забирает касания у капсулы. "
              + "Если переключатель серый — Приложения → Глюко‑остров → ⋮ → «Разрешить ограниченные "
              + "настройки». "
              + "Без спец. возможностей можно опустить остров ползунком «Отступ сверху» "
              + "ниже строки состояния.\n\n"
              + "На Samsung также: Настройки → Приложения → Глюко‑остров → Батарея → "
              + "«Без ограничений», иначе One UI может выгрузить службу.");

        Store.prefs(this).registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean overlay = Settings.canDrawOverlays(this);
        overlayBtn.setVisibility(overlay ? View.GONE : View.VISIBLE);
        notifBtn.setVisibility(Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                   != android.content.pm.PackageManager.PERMISSION_GRANTED
                ? View.VISIBLE : View.GONE);
        PowerManager pm = getSystemService(PowerManager.class);
        batteryBtn.setVisibility(pm.isIgnoringBatteryOptimizations(getPackageName())
                ? View.GONE : View.VISIBLE);
        boolean access = IslandAccess.instance != null;
        accessBtn.setVisibility(access ? View.GONE : View.VISIBLE);
        enable.setEnabled(overlay || access);
        listenerBtn.setVisibility(listenerEnabled() ? View.GONE : View.VISIBLE);
        if ((overlay || access) && Store.enabled(this)) IslandService.start(this);
        showLast();
    }

    @Override
    protected void onDestroy() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        showLast();
    }

    private boolean listenerEnabled() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName());
    }

    private static String hideText(String name, String v) {
        if (v == null || v.isEmpty()) return "";
        int i = v.lastIndexOf('|');
        String how = i >= 0 ? v.substring(i + 1) : v;
        if ("FAIL".equals(how)) return "⚠ " + name + ": Android не даёт убрать это постоянное "
                + "уведомление — отключите его вручную (зажать в шторке → Выключить).\n";
        return name + ": уведомление " + how + ".\n";
    }

    private void showLast() {
        SharedPreferences p = Store.prefs(this);
        long gt = p.getLong(Store.K_GDH_TIME, 0);
        float rate = p.getFloat(Store.K_GDH_RATE, Float.NaN);
        gdhLine.setText(gt == 0 ? "GlucoDataHandler: данных пока нет"
                : "GlucoDataHandler: тренд " + (Float.isNaN(rate) ? "нет" :
                    String.format(java.util.Locale.US, "%+.1f", rate))
                  + ", " + Math.max(0, (System.currentTimeMillis() - gt) / 60_000L) + " мин назад");
        String hs = hideText("JugglucoNG", p.getString(Store.K_HIDE_J, ""))
                + hideText("GlucoDataHandler", p.getString(Store.K_HIDE_G, ""));
        hideStatus.setText(hs.trim());
        hideStatus.setVisibility(hs.isEmpty() ? View.GONE : View.VISIBLE);
        long t = p.getLong(Store.K_TIME, 0);
        if (t == 0) {
            last.setText("Данных пока нет");
            status.setText("Ожидание xDrip‑broadcast от JugglucoNG");
            return;
        }
        double mg = p.getFloat(Store.K_MGDL, 0f);
        last.setText(Store.format(this, mg) + " " + Store.unit(this) + " "
                + Store.arrow(p.getString(Store.K_SLOPE, "")));
        last.setTextColor(Store.color(this, mg, false));
        long min = (System.currentTimeMillis() - t) / 60_000L;
        status.setText("Последний замер: " + (min <= 0 ? "только что" : min + " мин назад"));
    }

    // ---------------------------------------------------------------- UI helpers

    private void title(String s) {
        TextView t = label(30, Color.WHITE);
        t.setText(s);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
    }

    private void section(String s) {
        TextView t = label(13, Color.rgb(120, 170, 255));
        t.setText(s.toUpperCase());
        t.setPadding(0, dp(24), 0, dp(6));
    }

    private TextView label(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        col.addView(t);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setAllCaps(false);
        btn.setOnClickListener(l);
        col.addView(btn);
        return btn;
    }

    private void slider(final String name, final String key, final int min, int max, int value,
                        final String suffix) {
        final TextView t = label(15, Color.rgb(210, 210, 210));
        t.setText(name + ": " + value + suffix);
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                t.setText(name + ": " + (p + min) + suffix);
                Store.prefs(MainActivity.this).edit().putInt(key, p + min).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        col.addView(sb);
    }

    /** Порог хранится в мг/дл, показывается в выбранных единицах. */
    private void glucoseSlider(final String name, final String key, final int min, int max,
                               int value) {
        final TextView t = label(15, Color.rgb(210, 210, 210));
        t.setText(name + ": " + Store.format(this, value) + " " + Store.unit(this));
        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                int v = p + min;
                t.setText(name + ": " + Store.format(MainActivity.this, v) + " "
                        + Store.unit(MainActivity.this));
                Store.prefs(MainActivity.this).edit().putInt(key, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        col.addView(sb);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
