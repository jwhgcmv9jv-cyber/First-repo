package ru.gluco.island;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Экран настроек: текущее значение, предпросмотр острова, разрешения и параметры. */
public class MainActivity extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final long STALE_MS = 11 * 60_000L;

    private interface Check { boolean ok(); }
    private interface Format { String text(int v); }

    private ScrollView scroll;
    private LinearLayout col, permCard;
    private GradientDrawable glow;
    private TextView value, unit, meta, permTitle, jugState, gdhState, hideStatus, enableHint;
    private View jugDot, gdhDot;
    private ArrowView arrow;
    private Ui.RangeBar range;
    private Ui.IslandPreview preview;
    private Switch enable;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            showData();
            handler.postDelayed(this, 15_000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        build();
        Store.prefs(this).registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (canShow() && Store.enabled(this)) IslandService.start(this);
        showPermissions();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        showPermissions();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        showData();
        preview.requestLayout();
    }

    // ---------------------------------------------------------------- разметка

    private void build() {
        int keepScroll = scroll == null ? 0 : scroll.getScrollY();

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        col = column();
        col.setPadding(dp(16), dp(52), dp(16), dp(40));
        glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Ui.BG, Ui.BG});
        col.setBackground(glow);
        scroll.addView(col, new ViewGroup.LayoutParams(MATCH, WRAP));

        buildHeader();
        buildHero();
        permCard = card(null);
        buildRange();
        buildSize();
        buildSources();
        buildHelp();

        setContentView(scroll);
        showPermissions();
        showData();
        final int y = keepScroll;
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void buildHeader() {
        LinearLayout row = row();
        LinearLayout texts = column();
        TextView t = text("Глюко‑остров", 24, Ui.TEXT);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        texts.addView(t);
        enableHint = text("", 14, Ui.TEXT2);
        texts.addView(enableHint);
        row.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1f));

        enable = toggle(Store.enabled(this));
        enable.setContentDescription("Показывать остров");
        enable.setOnCheckedChangeListener((c, on) -> {
            Store.prefs(this).edit().putBoolean(Store.K_ENABLED, on).apply();
            if (on) IslandService.start(this); else IslandService.stop(this);
            showEnabled();
        });
        row.addView(enable);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(dp(6), 0, dp(6), dp(20));
        col.addView(row, lp);
    }

    /** Главная карточка: крупное значение, стрелка тренда, шкала. */
    private void buildHero() {
        LinearLayout hero = column();
        hero.setPadding(dp(6), 0, dp(6), dp(28));

        LinearLayout line = row();
        value = text("––", 92, Ui.TEXT);
        value.setTypeface(Ui.NUM);
        value.setIncludeFontPadding(false);
        value.setFontFeatureSettings("tnum");
        line.addView(value);

        LinearLayout side = column();
        arrow = new ArrowView(this);
        side.addView(arrow, new LinearLayout.LayoutParams(dp(46), dp(46)));
        unit = text("", 15, Ui.TEXT2);
        side.addView(unit, new LinearLayout.LayoutParams(WRAP, WRAP));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(WRAP, WRAP);
        sp.leftMargin = dp(14);
        line.addView(side, sp);
        hero.addView(line);

        meta = text("", 15, Ui.TEXT2);
        meta.setPadding(0, 0, 0, dp(16));
        hero.addView(meta);

        range = new Ui.RangeBar(this);
        hero.addView(range, new LinearLayout.LayoutParams(MATCH, dp(22)));
        col.addView(hero);
    }

    private void addPreview(LinearLayout parent) {
        preview = new Ui.IslandPreview(this);
        preview.setContentDescription("Предпросмотр островка");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(8);
        parent.addView(preview, lp);
    }

    /** Список разрешений: невыданные — с кнопкой, выданные — с галочкой. */
    private void showPermissions() {
        permCard.removeAllViews();
        int[] done = {0, 0};
        LinearLayout list = column();

        addPermission(list, done, "Поверх других окон", "Чтобы рисовать островок",
                () -> Settings.canDrawOverlays(this),
                () -> open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self())));
        addPermission(list, done, "Специальные возможности", "Чтобы островок откликался на нажатия",
                () -> IslandAccess.instance != null,
                () -> open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        if (Build.VERSION.SDK_INT >= 33) {
            addPermission(list, done, "Уведомления", "Чтобы видеть сахар на экране блокировки",
                    () -> checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            == PackageManager.PERMISSION_GRANTED,
                    () -> requestPermissions(
                            new String[]{"android.permission.POST_NOTIFICATIONS"}, 1));
        }
        addPermission(list, done, "Работа в фоне", "Чтобы система не выгружала островок",
                () -> getSystemService(PowerManager.class)
                        .isIgnoringBatteryOptimizations(getPackageName()),
                () -> {
                    if (!open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self())))
                        open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                });
        addPermission(list, done, "Доступ к уведомлениям", "Чтобы убирать лишнее из шторки",
                this::listenerEnabled,
                () -> open(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));

        boolean all = done[0] == done[1];
        permTitle = heading(all ? "Всё готово к работе" : "Осталось настроить: " + (done[1] - done[0]));
        permCard.addView(permTitle);
        // Всё выдано — список больше не нужен, остаётся одна строка.
        if (all) permTitle.setPadding(0, 0, 0, 0); else permCard.addView(list);
        showEnabled();
    }

    private void addPermission(LinearLayout list, int[] done, String name, String why,
                               Check check, Runnable action) {
        boolean ok = check.ok();
        done[1]++;
        if (ok) done[0]++;

        LinearLayout r = row();
        r.setPadding(0, dp(10), 0, dp(10));
        LinearLayout texts = column();
        texts.addView(text(name, 16, ok ? Ui.TEXT2 : Ui.TEXT));
        if (!ok) texts.addView(text(why, 13, Ui.TEXT2));
        texts.setPadding(0, 0, dp(14), 0);
        r.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1f));

        if (ok) {
            TextView v = text("✓", 18, Ui.OK);
            v.setContentDescription("Включено");
            r.addView(v);
        } else {
            TextView v = pill("Включить", Ui.ACCENT, Ui.BG);
            v.setOnClickListener(x -> action.run());
            r.addView(v);
        }
        list.addView(r);
    }

    private void buildRange() {
        LinearLayout c = card("Глюкоза");

        LinearLayout r = row();
        r.addView(text("Единицы", 16, Ui.TEXT), new LinearLayout.LayoutParams(0, WRAP, 1f));
        LinearLayout seg = row();
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        seg.setBackground(Ui.round(Ui.CARD_STROKE, dp(22)));
        boolean mmol = Store.mmol(this);
        seg.addView(segment("ммоль/л", mmol, true));
        seg.addView(segment("мг/дл", !mmol, false));
        r.addView(seg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(12);
        c.addView(r, lp);

        Format g = v -> Store.format(this, v) + " " + Store.unit(this);
        slider(c, "Низкий, ниже", Store.K_LOW, 40, 120, Store.low(this), g, Ui.LOW);
        slider(c, "Высокий, выше", Store.K_HIGH, 120, 300, Store.high(this), g, Ui.WARN);
    }

    private TextView segment(String s, boolean on, boolean mmol) {
        TextView t = text(s, 14, on ? Ui.BG : Ui.TEXT2);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(38));
        t.setPadding(dp(14), 0, dp(14), 0);
        if (on) t.setBackground(Ui.round(Ui.ACCENT, dp(19)));
        t.setOnClickListener(v -> {
            if (Store.mmol(this) == mmol) return;
            Store.prefs(this).edit().putBoolean(Store.K_MMOL, mmol).apply();
            build();
        });
        return t;
    }

    private void buildSize() {
        LinearLayout c = card("Положение и размер");
        addPreview(c);
        Format d = v -> v + " dp", pc = v -> v + " %";
        slider(c, "Отступ сверху", Store.K_Y, 0, 120, Store.offsetY(this), d, Ui.ACCENT);
        slider(c, "Промежуток под камеру", Store.K_GAP, 0, 90, Store.cameraGap(this), d, Ui.ACCENT);
        slider(c, "Высота капсулы", Store.K_H, 20, 60, Store.height(this), d, Ui.ACCENT);
        slider(c, "Текст и стрелка", Store.K_SCALE, 60, 160, Store.scale(this), pc, Ui.ACCENT);
        slider(c, "Поля по краям", Store.K_PAD, 4, 40, Store.padding(this), d, Ui.ACCENT);
        slider(c, "Ширина карточки", Store.K_EW, 200, 420, Store.expandedWidth(this), d, Ui.ACCENT);

        TextView reset = pill("Сбросить размеры", Ui.CARD_STROKE, Ui.TEXT);
        reset.setOnClickListener(v -> {
            SharedPreferences.Editor e = Store.prefs(this).edit();
            for (String k : Store.SIZE_KEYS) e.remove(k);
            e.remove(Store.K_Y).remove(Store.K_GAP).apply();
            build();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.topMargin = dp(8);
        c.addView(reset, lp);
    }

    private void buildSources() {
        LinearLayout c = card("Источники данных");
        jugDot = new View(this);
        jugState = text("", 14, Ui.TEXT2);
        c.addView(source("Глюкоза", jugDot, jugState));
        gdhDot = new View(this);
        gdhState = text("", 14, Ui.TEXT2);
        c.addView(source("Тренд", gdhDot, gdhState));

        LinearLayout r = row();
        r.setPadding(0, dp(10), 0, 0);
        LinearLayout texts = column();
        texts.addView(text("Убирать их из шторки", 16, Ui.TEXT));
        texts.addView(text("Тревоги остаются на месте", 13, Ui.TEXT2));
        r.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1f));
        Switch hide = toggle(Store.prefs(this).getBoolean(Store.K_HIDE, true));
        hide.setContentDescription("Убирать уведомления из шторки");
        hide.setOnCheckedChangeListener((b, on) ->
                Store.prefs(this).edit().putBoolean(Store.K_HIDE, on).apply());
        r.addView(hide);
        c.addView(r);

        hideStatus = text("", 13, Ui.TEXT2);
        hideStatus.setPadding(0, dp(8), 0, 0);
        c.addView(hideStatus);
    }

    private View source(String name, View dot, TextView state) {
        LinearLayout r = row();
        r.setPadding(0, dp(8), 0, dp(8));
        dot.setBackground(Ui.round(Ui.TEXT3, dp(5)));
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(10), dp(10));
        dl.rightMargin = dp(12);
        r.addView(dot, dl);
        r.addView(text(name, 16, Ui.TEXT), new LinearLayout.LayoutParams(0, WRAP, 1f));
        r.addView(state);
        return r;
    }

    private void buildHelp() {
        LinearLayout c = card(null);
        help(c, "Как подключить данные",
                "1. JugglucoNG → Настройки → «xDrip broadcast» → отметьте «Глюко‑остров».\n\n"
              + "2. Там же включите «Glucodata broadcast» и отметьте «Глюко‑остров»: значение и тренд "
              + "придут одним пакетом сразу с замером.\n\n"
              + "3. Если нужен тренд из GlucoDataHandler: Настройки → Передача данных → "
              + "«Glucodata broadcast» → отметьте «Глюко‑остров».\n\n"
              + "Значение появится со следующим замером.");
        help(c, "Жесты островка",
                "Нажатие на островок — карточка.\n"
              + "Нажатие на карточку — открыть JugglucoNG.\n"
              + "Смахнуть карточку вбок или вверх — убрать.\n"
              + "Двойное нажатие на островок — открыть JugglucoNG.\n"
              + "Долгое нажатие — эти настройки.");
        help(c, "Переключатель в настройках серый",
                "Настройки → Приложения → Глюко‑остров → ⋮ вверху справа → «Разрешить ограниченные "
              + "настройки». Затем включите переключатель ещё раз.");
        help(c, "Уведомление не убирается из шторки",
                "Android может не дать убрать постоянное уведомление чужой службы. Зажмите его в шторке "
              + "и выключите эту категорию. Не выключайте категории с тревогами. Островок продолжит "
              + "работать: данные идут не через уведомления.");
    }

    /** Раскрывающийся пункт справки. */
    private void help(LinearLayout parent, String q, String a) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(48));
        r.addView(text(q, 16, Ui.TEXT), new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView sign = text("+", 22, Ui.TEXT2);
        r.addView(sign);
        TextView body = text(a, 15, Ui.TEXT2);
        body.setLineSpacing(0, 1.2f);
        body.setPadding(0, 0, dp(16), dp(14));
        body.setVisibility(View.GONE);
        r.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            sign.setText(open ? "−" : "+");
        });
        parent.addView(r);
        parent.addView(body);
    }

    // ---------------------------------------------------------------- данные

    private void showEnabled() {
        boolean can = canShow();
        enable.setEnabled(can);
        enable.setAlpha(can ? 1f : 0.6f);
        enableHint.setText(!can ? "Сначала выдайте разрешения ниже"
                : enable.isChecked() ? "Островок включён" : "Островок выключен");
    }

    private void showData() {
        SharedPreferences p = Store.prefs(this);
        long now = System.currentTimeMillis();
        long t = p.getLong(Store.K_TIME, 0);
        double mg = p.getFloat(Store.K_MGDL, 0f);
        boolean have = t > 0 && mg > 0;
        boolean stale = have && now - t > STALE_MS;

        // Стрелка — та же логика, что и в самом островке.
        long gt = p.getLong(Store.K_GDH_TIME, 0);
        float rate = p.getFloat(Store.K_GDH_RATE, Float.NaN);
        boolean gFresh = gt > 0 && now - gt <= STALE_MS;
        String slope = p.getString(Store.K_SLOPE, "");
        boolean byRate = gFresh && !Float.isNaN(rate);
        float deg = byRate ? Store.rateDegrees(rate) : Store.slopeDegrees(slope);
        boolean twin = byRate ? Math.abs(rate) >= 3f : slope.startsWith("Double");
        boolean hasArrow = have && !stale && !Float.isNaN(deg);

        int color = have ? Store.color(this, mg, stale) : Ui.TEXT3;
        value.setText(have ? Store.format(this, mg) : "––");
        value.setTextColor(color);
        value.setTypeface(have ? Ui.NUM : Typeface.create("sans-serif-thin", Typeface.NORMAL));
        unit.setText(Store.unit(this));
        arrow.set(hasArrow, hasArrow ? deg : 0f, twin, color);
        meta.setText(!have ? "Ждём первый замер от JugglucoNG"
                : stale ? "Нет новых данных, последний замер " + ago(now - t)
                : (mg < Store.low(this) ? "Низкий" : mg > Store.high(this) ? "Высокий" : "В норме")
                    + ", замер " + ago(now - t));
        range.set(Store.low(this), Store.high(this), have ? (float) mg : Float.NaN);
        glow.setColors(new int[]{Ui.alpha(color, have && !stale ? 0x38 : 0x14), Ui.BG, Ui.BG, Ui.BG});

        // Пока данных нет, островок показан с примером значения.
        if (have) {
            preview.set(Store.format(this, mg), Math.max(0, (now - t) / 60_000L) + "′",
                    hasArrow ? deg : Float.NaN, twin, color);
        } else {
            preview.set(Store.format(this, 106), "2′", 0f, false, Ui.OK);
        }

        source(jugDot, jugState, t, now);
        source(gdhDot, gdhState, gt, now);

        String hs = hideText("JugglucoNG", p.getString(Store.K_HIDE_J, ""))
                + hideText("GlucoDataHandler", p.getString(Store.K_HIDE_G, ""));
        hideStatus.setText(hs.trim());
        hideStatus.setVisibility(hs.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void source(View dot, TextView state, long time, long now) {
        boolean fresh = time > 0 && now - time <= STALE_MS;
        ((GradientDrawable) dot.getBackground())
                .setColor(time == 0 ? Ui.TEXT3 : fresh ? Ui.OK : Ui.WARN);
        state.setText(time == 0 ? "данных ещё не было" : ago(now - time));
    }

    private static String ago(long ms) {
        long m = Math.max(0, ms / 60_000L);
        if (m == 0) return "только что";
        if (m < 60) return m + " мин назад";
        if (m < 48 * 60) return m / 60 + " ч назад";
        return m / 1440 + " дн назад";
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

    private boolean canShow() {
        return Settings.canDrawOverlays(this) || IslandAccess.instance != null;
    }

    private Uri self() { return Uri.parse("package:" + getPackageName()); }

    private boolean open(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- элементы

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout card(String title) {
        LinearLayout c = column();
        c.setBackground(Ui.round(Ui.CARD, dp(20)));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        if (title != null) c.addView(heading(title));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(14);
        col.addView(c, lp);
        return c;
    }

    private TextView heading(String s) {
        TextView t = text(s, 18, Ui.TEXT);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private TextView text(String s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    private TextView pill(String s, int bg, int fg) {
        TextView t = text(s, 14, fg);
        t.setTypeface(Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(44));
        t.setPadding(dp(18), 0, dp(18), 0);
        t.setBackground(Ui.ripple(Ui.round(bg, dp(22)), dp(22)));
        return t;
    }

    private Switch toggle(boolean on) {
        Switch s = new Switch(this);
        int[][] st = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(st, new int[]{Color.WHITE, 0xFFB4BBC8}));
        s.setTrackTintList(new ColorStateList(st, new int[]{Ui.ACCENT, 0xFF4A5160}));
        s.setMinHeight(dp(48));
        s.setChecked(on);
        return s;
    }

    private void slider(LinearLayout parent, String name, String key, int min, int max, int val,
                        Format f, int color) {
        LinearLayout r = row();
        r.setPadding(0, dp(8), 0, 0);
        r.addView(text(name, 16, Ui.TEXT), new LinearLayout.LayoutParams(0, WRAP, 1f));
        TextView v = text(f.text(val), 15, Ui.TEXT2);
        v.setTypeface(Ui.MEDIUM);
        r.addView(v);
        parent.addView(r);

        SeekBar sb = new SeekBar(this);
        sb.setContentDescription(name);
        sb.setMax(max - min);
        sb.setProgress(val - min);
        sb.setProgressTintList(ColorStateList.valueOf(color));
        sb.setThumbTintList(ColorStateList.valueOf(color));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF6A7283));
        sb.setMinimumHeight(dp(40));
        sb.setPadding(dp(8), 0, dp(8), 0);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                v.setText(f.text(p + min));
                if (user) Store.prefs(MainActivity.this).edit().putInt(key, p + min).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(sb, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private int dp(float v) { return Ui.dp(this, v); }
}
