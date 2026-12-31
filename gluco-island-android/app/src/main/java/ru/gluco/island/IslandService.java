package ru.gluco.island;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;

/**
 * Foreground-служба, которая держит над экраном «динамический остров» —
 * чёрную капсулу вокруг фронтальной камеры с уровнем глюкозы.
 */
public class IslandService extends Service
        implements SharedPreferences.OnSharedPreferenceChangeListener {

    static volatile boolean running = false;
    private static volatile IslandService self;
    /** Контекст, в котором создаётся окно: служба спец. возможностей или эта служба. */
    private Context ui;
    private WindowManager wmUsed;

    /** Перенести капсулу в окно спец. возможностей (или обратно), когда та включилась/выключилась. */
    static void rebuildNow() {
        final IslandService s = self;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override public void run() {
                if (s.root != null) s.rebuildOverlay();
                else if (s.canShow()) s.addOverlay();
            }
        });
    }

    private boolean canShow() {
        return IslandAccess.instance != null || Settings.canDrawOverlays(this);
    }

    private static final int NOTIF_ID = 1;
    private static final long STALE_MS = 11 * 60_000L;   // > 2 пропущенных замеров
    private static final long AUTO_COLLAPSE_MS = 8000;

    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private FrameLayout root;          // окно оверлея
    private FrameLayout pill;          // сама капсула
    private GradientDrawable pillBg;
    private LinearLayout compact, expanded;
    private View dot;
    private TextView cValue, cAge;
    private TextView eValue, eUnit, eDelta, eAge;
    private ArrowView cArrow, eArrow;
    private Ui.RangeBar eRange;
    private boolean isExpanded = false;
    private boolean mivoActive = false;   // на экране общий островок Mivo+
    private long mivoTime = 0;            // когда Mivo последний раз сообщил состояние
    private android.net.ConnectivityManager.NetworkCallback vpnCallback;
    private ValueAnimator sizeAnim;
    private ObjectAnimator pulse;
    private String lastNotifText = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 15_000);
        }
    };
    private final Runnable collapser = new Runnable() {
        @Override public void run() { setExpanded(false); }
    };

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, IslandService.class));
        } catch (RuntimeException e) {
            // Android 12+ может запретить старт из фона — тогда служба поднимется
            // при следующем открытии приложения или перезагрузке.
        }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, IslandService.class));
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        LockNotifier.createChannel(this);
        Notification n = LockNotifier.build(this, false, "––", "", "", Float.NaN, false,
                Color.GRAY, "Ожидание данных от JugglucoNG…", 0);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        self = this;
        if (canShow()) addOverlay();
        Store.prefs(this).registerOnSharedPreferenceChangeListener(this);
        handler.post(ticker);
        // Экран включили / разблокировали — сразу перерисовать (возраст замера, цвет).
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, f);
        // Mivo+ сообщает, показан ли его общий островок.
        IntentFilter mf = new IntentFilter(Mivo.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(mivoReceiver, mf, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(mivoReceiver, mf);
        }
        // Служба (пере)запустилась при включённом VPN Mivo+: его островок, скорее всего, уже
        // на экране, а сообщает он только об изменениях — сразу прячем свою капсулу.
        if (Mivo.vpnActive(this)
                && getPackageManager().getLaunchIntentForPackage(Mivo.PKG) != null) {
            mivoActive = true;
            mivoTime = System.currentTimeMillis();
            applyVisibility();
        }
        // VPN включился/выключился — пересчитать видимость сразу, а не через 15 с.
        try {
            android.net.ConnectivityManager cm =
                    getSystemService(android.net.ConnectivityManager.class);
            vpnCallback = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) { post(); }
                @Override public void onLost(android.net.Network n) { post(); }
                private void post() {
                    handler.post(new Runnable() { @Override public void run() { applyVisibility(); } });
                    handler.postDelayed(new Runnable() { @Override public void run() { applyVisibility(); } }, 1500);
                }
            };
            cm.registerNetworkCallback(new android.net.NetworkRequest.Builder()
                    .addTransportType(android.net.NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build(), vpnCallback);
        } catch (RuntimeException ignored) {}
    }

    private final BroadcastReceiver mivoReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            mivoActive = i.getBooleanExtra("active", false);
            mivoTime = System.currentTimeMillis();
            if (mivoActive) setExpanded(false);
            applyVisibility();
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(ticker);
            handler.post(ticker);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (root == null && canShow()) addOverlay();
        refresh();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        self = null;
        handler.removeCallbacksAndMessages(null);
        Store.prefs(this).unregisterOnSharedPreferenceChangeListener(this);
        try { unregisterReceiver(screenReceiver); } catch (RuntimeException ignored) {}
        try { unregisterReceiver(mivoReceiver); } catch (RuntimeException ignored) {}
        if (vpnCallback != null) {
            try {
                getSystemService(android.net.ConnectivityManager.class)
                        .unregisterNetworkCallback(vpnCallback);
            } catch (RuntimeException ignored) {}
        }
        if (pulse != null) pulse.cancel();
        if (root != null) {
            try { wmUsed.removeView(root); } catch (RuntimeException ignored) {}
            root = null;
        }
        super.onDestroy();
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (java.util.Arrays.asList(Store.SIZE_KEYS).contains(key) && root != null) {
            // Размеры поменялись — пересоздаём капсулу, когда ползунок остановится.
            handler.removeCallbacks(rebuilder);
            handler.postDelayed(rebuilder, 150);
            return;
        }
        if (Store.K_Y.equals(key) && root != null) {
            lp.y = dp(Store.offsetY(this));
            wmUsed.updateViewLayout(root, lp);
        }
        if (Store.K_GAP.equals(key) && compact != null) {
            View gap = compact.findViewWithTag("gap");
            gap.getLayoutParams().width = dp(Store.cameraGap(this));
            gap.requestLayout();
        }
        refresh();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        applyVisibility();
    }

    /** Прячем остров в альбомной ориентации и пока показан общий островок Mivo+. */
    private void applyVisibility() {
        if (root == null) return;
        boolean vpn = Mivo.vpnActive(this);
        // Mivo сообщает «показан» иногда раньше, чем VPN появляется в системе, — первые 20 с
        // верим ему на слово. Потом, если VPN так и нет (Mivo выгрузили и он не успел сказать
        // «убран»), показываем свою капсулу, чтобы сахар не пропал с экрана.
        boolean mivoShown = mivoActive
                && (vpn || System.currentTimeMillis() - mivoTime < 20_000L);
        boolean landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        setHidden(landscape || mivoShown);
    }

    /**
     * Спрятать капсулу целиком: не только сделать невидимой, но и пропускать касания
     * насквозь. Иначе пустое окно над камерой забирает нажатия у островка Mivo.
     */
    private void setHidden(boolean hidden) {
        int f = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        boolean was = (lp.flags & f) != 0;
        root.setVisibility(hidden ? View.GONE : View.VISIBLE);
        if (was == hidden) return;
        if (hidden) lp.flags |= f; else lp.flags &= ~f;
        try { wmUsed.updateViewLayout(root, lp); } catch (RuntimeException ignored) {}
    }

    // ---------------------------------------------------------------- overlay

    private void addOverlay() {
        IslandAccess acc = IslandAccess.instance;
        ui = acc != null ? acc : this;
        wmUsed = (WindowManager) ui.getSystemService(WINDOW_SERVICE);
        root = new FrameLayout(ui);

        pillBg = new GradientDrawable();
        pillBg.setColor(Color.BLACK);
        pill = new FrameLayout(ui);
        pill.setBackground(pillBg);
        pill.setClipToOutline(true);
        pill.setElevation(dp(4));

        compact = buildCompact();
        expanded = buildExpanded();
        expanded.setAlpha(0f);
        expanded.setVisibility(View.GONE);
        pill.addView(compact, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));
        pill.addView(expanded, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        root.addView(pill, new FrameLayout.LayoutParams(dp(120), pillH(), Gravity.CENTER_HORIZONTAL));

        // Островок: нажатие — открыть карточку, двойное — открыть JugglucoNG, долгое — настройки.
        // Карточка: нажатие — открыть JugglucoNG, смахивание (вбок или вверх) — убрать.
        final android.view.GestureDetector gd = new android.view.GestureDetector(ui,
                new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(android.view.MotionEvent e) { return true; }

            @Override public boolean onSingleTapConfirmed(android.view.MotionEvent e) {
                if (isExpanded) {
                    if (openJuggluco()) setExpanded(false);
                } else {
                    setExpanded(true);
                }
                return true;
            }

            @Override public boolean onDoubleTap(android.view.MotionEvent e) {
                if (openJuggluco()) {
                    if (isExpanded) setExpanded(false);
                } else {
                    setExpanded(!isExpanded);   // JugglucoNG не найден — хотя бы карточка
                }
                return true;
            }

            @Override public void onLongPress(android.view.MotionEvent e) {
                Intent i = new Intent(IslandService.this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        });
        final int slop = android.view.ViewConfiguration.get(ui).getScaledTouchSlop();
        pill.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            boolean dragging;
            android.view.VelocityTracker vt;

            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        dragging = false;
                        if (vt != null) vt.recycle();
                        vt = android.view.VelocityTracker.obtain();
                        vt.addMovement(e);
                        return gd.onTouchEvent(e);

                    case android.view.MotionEvent.ACTION_MOVE: {
                        if (vt != null) vt.addMovement(e);
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging && isExpanded && Math.hypot(dx, dy) > slop) {
                            dragging = true;
                            handler.removeCallbacks(collapser);
                            android.view.MotionEvent c = android.view.MotionEvent.obtain(e);
                            c.setAction(android.view.MotionEvent.ACTION_CANCEL);
                            gd.onTouchEvent(c);    // это уже не нажатие
                            c.recycle();
                        }
                        if (dragging) {
                            dragTo(dx, Math.min(0f, dy));
                            return true;
                        }
                        return gd.onTouchEvent(e);
                    }

                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            dragging = false;
                            float vx = 0, vy = 0;
                            if (vt != null) {
                                vt.addMovement(e);
                                vt.computeCurrentVelocity(1000);
                                vx = vt.getXVelocity();
                                vy = vt.getYVelocity();
                            }
                            float dx = e.getRawX() - downX, dy = Math.min(0f, e.getRawY() - downY);
                            boolean away = Math.abs(dx) > pill.getWidth() * 0.3f
                                    || -dy > pill.getHeight() * 0.35f
                                    || Math.abs(vx) > dp(900) || vy < -dp(900);
                            endDrag(away, dx, dy, vx, vy);
                            return true;
                        }
                        return gd.onTouchEvent(e);
                }
                return gd.onTouchEvent(e);
            }
        });

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                acc != null ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                            : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(Store.offsetY(this));
        if (Build.VERSION.SDK_INT >= 28) {
            // Разрешаем рисовать в зоне выреза под камеру.
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        try {
            wmUsed.addView(root, lp);
        } catch (RuntimeException e) {
            // Окно спец. возможностей не создалось — пробуем обычный оверлей.
            root = null;
            pill = null;
            if (acc != null && Settings.canDrawOverlays(this)) {
                IslandAccess.instance = null;
                addOverlay();
            }
            return;
        }
        onConfigurationChanged(getResources().getConfiguration());
        refresh();
    }

    private LinearLayout buildCompact() {
        LinearLayout l = new LinearLayout(ui);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(Store.padding(this)), 0, dp(Store.padding(this)), 0);

        dot = new View(ui);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.GRAY);
        dot.setBackground(d);
        l.addView(dot, new LinearLayout.LayoutParams(sdp(8), sdp(8)));

        cValue = text(15, Color.WHITE, true);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.leftMargin = dp(6);
        l.addView(cValue, vp);

        View gap = new View(ui);       // место под глазок камеры
        gap.setTag("gap");
        l.addView(gap, new LinearLayout.LayoutParams(dp(Store.cameraGap(this)), 1));

        cArrow = new ArrowView(ui);
        l.addView(cArrow, new LinearLayout.LayoutParams(sdp(20), sdp(20)));

        cAge = text(12, Color.rgb(160, 160, 160), false);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.leftMargin = dp(5);
        l.addView(cAge, ap);
        return l;
    }

    private LinearLayout buildExpanded() {
        LinearLayout l = new LinearLayout(ui);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(22), dp(40), dp(22), dp(16));   // сверху — отступ под камеру

        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        eValue = text(56, Color.WHITE, true);
        eValue.setTypeface(Ui.NUM);
        row.addView(eValue);
        eUnit = text(14, Color.rgb(170, 170, 170), false);
        LinearLayout.LayoutParams up = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        up.leftMargin = dp(6);
        up.bottomMargin = sdp(5);
        row.addView(eUnit, up);
        View spacer = new View(ui);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        eArrow = new ArrowView(ui);
        row.addView(eArrow, new LinearLayout.LayoutParams(sdp(48), sdp(48)));
        l.addView(row);

        eRange = new Ui.RangeBar(ui);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(18));
        rp.topMargin = dp(8);
        rp.bottomMargin = dp(8);
        l.addView(eRange, rp);

        LinearLayout row2 = new LinearLayout(ui);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        eDelta = text(14, Color.WHITE, false);
        row2.addView(eDelta);
        View sp2 = new View(ui);
        row2.addView(sp2, new LinearLayout.LayoutParams(0, 1, 1f));
        eAge = text(14, Color.rgb(170, 170, 170), false);
        row2.addView(eAge);
        l.addView(row2);
        return l;
    }

    // ---------------------------------------------------------------- swipe

    private ValueAnimator dragAnim;

    /** Карточка едет за пальцем: двигаем само окно (иначе она обрежется краями окна). */
    private void dragTo(float dx, float dy) {
        if (dragAnim != null) dragAnim.cancel();
        lp.x = Math.round(dx);
        lp.y = dp(Store.offsetY(this)) + Math.round(dy);
        float k = Math.max(Math.abs(dx) / Math.max(1, pill.getWidth()),
                -dy / Math.max(1, pill.getHeight()));
        pill.setAlpha(1f - Math.min(1f, k) * 0.7f);
        try { wmUsed.updateViewLayout(root, lp); } catch (RuntimeException ignored) {}
    }

    /** Отпустили: улетает и сворачивается — или возвращается на место. */
    private void endDrag(final boolean away, float dx, float dy, float vx, float vy) {
        final float x0 = dx, y0 = dy;
        final float x1, y1;
        if (away) {
            int w = getResources().getDisplayMetrics().widthPixels;
            boolean up = -dy > Math.abs(dx) || (vy < -Math.abs(vx) && Math.abs(dx) < dp(40));
            x1 = up ? dx : Math.signum(dx != 0 ? dx : vx) * w;
            y1 = up ? -pill.getHeight() - dp(40) : dy;
        } else {
            x1 = 0;
            y1 = 0;
        }
        final float a0 = pill.getAlpha(), a1 = away ? 0f : 1f;
        dragAnim = ValueAnimator.ofFloat(0f, 1f);
        dragAnim.setDuration(away ? 200 : 250);
        dragAnim.setInterpolator(away ? new android.view.animation.AccelerateInterpolator()
                : new android.view.animation.OvershootInterpolator(1.2f));
        dragAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                if (root == null) return;
                float f = (float) a.getAnimatedValue();
                lp.x = Math.round(x0 + (x1 - x0) * f);
                lp.y = dp(Store.offsetY(IslandService.this)) + Math.round(y0 + (y1 - y0) * f);
                pill.setAlpha(a0 + (a1 - a0) * f);
                try { wmUsed.updateViewLayout(root, lp); } catch (RuntimeException ignored) {}
            }
        });
        dragAnim.addListener(new android.animation.AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (root == null || cancelled) return;
                if (away) {
                    // Мгновенно сворачиваем в капсулу и проявляем её на обычном месте.
                    if (sizeAnim != null) sizeAnim.cancel();
                    isExpanded = false;
                    handler.removeCallbacks(collapser);
                    expanded.setVisibility(View.GONE);
                    expanded.setAlpha(0f);
                    compact.setVisibility(View.VISIBLE);
                    compact.setAlpha(1f);
                    int[] t = targetSize(false);
                    animateSize(t[0], t[1], t[1] / 2f, 0);
                    lp.x = 0;
                    lp.y = dp(Store.offsetY(IslandService.this));
                    try { wmUsed.updateViewLayout(root, lp); } catch (RuntimeException ignored) {}
                    pill.animate().alpha(1f).setDuration(200).start();
                } else {
                    handler.postDelayed(collapser, AUTO_COLLAPSE_MS);
                }
            }
        });
        dragAnim.start();
    }

    private void setExpanded(final boolean e) {
        if (pill == null) return;
        isExpanded = e;
        handler.removeCallbacks(collapser);
        if (e) handler.postDelayed(collapser, AUTO_COLLAPSE_MS);

        final View show = e ? expanded : compact;
        final View hide = e ? compact : expanded;
        show.setVisibility(View.VISIBLE);
        show.animate().alpha(1f).setDuration(220).setStartDelay(e ? 120 : 80).start();
        hide.animate().alpha(0f).setDuration(120).setStartDelay(0).withEndAction(new Runnable() {
            @Override public void run() {
                // Пользователь мог успеть снова нажать — скрываем, только если вид всё ещё лишний.
                if ((hide == compact) == isExpanded) hide.setVisibility(View.GONE);
            }
        }).start();

        int[] target = targetSize(e);
        animateSize(target[0], target[1], e ? dp(30) : target[1] / 2f, 380);
    }

    /** Размер капсулы для текущего содержимого. */
    private int[] targetSize(boolean e) {
        if (e) {
            int w = Math.min(dp(Store.expandedWidth(this)), getResources().getDisplayMetrics().widthPixels - dp(24));
            expanded.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            return new int[]{w, expanded.getMeasuredHeight()};
        }
        compact.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(pillH(), View.MeasureSpec.EXACTLY));
        return new int[]{compact.getMeasuredWidth(), pillH()};
    }

    private void animateSize(int tw, int th, float tr, long ms) {
        if (sizeAnim != null) sizeAnim.cancel();
        final ViewGroup.LayoutParams p = pill.getLayoutParams();
        final int w0 = p.width, h0 = p.height;
        final float r0 = pillBg.getCornerRadius();
        final int w1 = tw, h1 = th;
        final float r1 = tr;
        if (ms <= 0) {
            p.width = w1; p.height = h1; pillBg.setCornerRadius(r1);
            pill.setLayoutParams(p);
            return;
        }
        sizeAnim = ValueAnimator.ofFloat(0f, 1f);
        sizeAnim.setDuration(ms);
        // Пружинистая кривая «как у острова»: быстрый старт, мягкий финиш с лёгким перелётом.
        sizeAnim.setInterpolator(new PathInterpolator(0.3f, 1.25f, 0.4f, 1f));
        sizeAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float f = (float) a.getAnimatedValue();
                p.width = Math.max(1, Math.round(w0 + (w1 - w0) * f));
                p.height = Math.max(1, Math.round(h0 + (h1 - h0) * f));
                pillBg.setCornerRadius(Math.max(0f, r0 + (r1 - r0) * f));
                pill.setLayoutParams(p);
            }
        });
        sizeAnim.start();
    }

    // ---------------------------------------------------------------- data

    private void refresh() {
        SharedPreferences p = Store.prefs(this);
        long time = p.getLong(Store.K_TIME, 0);
        double mgdl = p.getFloat(Store.K_MGDL, 0f);
        String slope = p.getString(Store.K_SLOPE, "");
        long now = System.currentTimeMillis();

        // Данные GlucoDataHandler: тренд (rate) и запасное значение глюкозы.
        long gTime = p.getLong(Store.K_GDH_TIME, 0);
        float gRate = p.getFloat(Store.K_GDH_RATE, Float.NaN);
        float gMgdl = p.getFloat(Store.K_GDH_MGDL, 0f);
        boolean gFresh = gTime > 0 && now - gTime <= STALE_MS;
        // Значение — из JugglucoNG; если от него давно ничего нет, берём из GDH.
        if ((time == 0 || now - time > STALE_MS) && gFresh && gMgdl > 0) {
            mgdl = gMgdl;
            time = gTime;
            slope = "";
        }
        boolean have = time > 0 && mgdl > 0;
        boolean stale = !have || now - time > STALE_MS;
        long ageMin = have ? Math.max(0, (now - time) / 60_000L) : -1;

        String value = have ? Store.format(this, mgdl) : "––";
        String arrow = stale ? "" : Store.arrow(slope);
        // Стрелка — из GlucoDataHandler; если его данных нет — по наклону из xDrip.
        float deg;
        boolean twin;
        if (gFresh && !Float.isNaN(gRate)) {
            deg = Store.rateDegrees(gRate);
            twin = Math.abs(gRate) >= 3f;
            arrow = Math.abs(gRate) >= 3f ? (gRate > 0 ? "⇈" : "⇊")
                    : deg > 60 ? "↑" : deg > 20 ? "↗" : deg >= -20 ? "→" : deg >= -60 ? "↘" : "↓";
        } else {
            deg = Store.slopeDegrees(slope);
            twin = "DoubleUp".equals(slope) || "DoubleDown".equals(slope);
        }
        boolean hasArrow = !stale && !Float.isNaN(deg);
        int color = have ? Store.color(this, mgdl, stale) : Color.GRAY;

        String delta = "";
        long prevTime = p.getLong(Store.K_PREV_TIME, 0);
        if (have && prevTime > 0 && time - prevTime < 16 * 60_000L) {
            delta = Store.formatDelta(this, mgdl - p.getFloat(Store.K_PREV_MGDL, 0f));
        }

        String sub = !have ? "Ожидание данных от JugglucoNG…"
                : stale ? "нет новых данных"
                : delta.isEmpty() ? "" : delta + " за "
                        + Math.max(1, Math.round((time - prevTime) / 60_000.0)) + " мин";
        updateNotification(have, value, arrow, hasArrow ? deg : Float.NaN, twin, color, sub, time);
        if (have && !stale) Mivo.send(this, value, Store.unit(this), hasArrow ? arrow : "",
                time, color, (float) mgdl, hasArrow ? deg : Float.NaN, delta.isEmpty() ? "" : sub);
        applyVisibility();

        if (pill == null) return;

        ((GradientDrawable) dot.getBackground()).setColor(color);
        cValue.setText(value);
        cValue.setTextColor(stale ? Color.rgb(160, 160, 160) : Color.WHITE);
        cArrow.set(hasArrow, hasArrow ? deg : 0f, twin, color);
        cAge.setText(ageMin < 0 ? "" : ageMin + "′");

        eValue.setText(value);
        eValue.setTextColor(color);
        eUnit.setText(Store.unit(this));
        eRange.set(Store.low(this), Store.high(this), have ? (float) mgdl : Float.NaN);
        eArrow.set(hasArrow, hasArrow ? deg : 0f, twin, color);
        eDelta.setText(delta.isEmpty() ? "" : delta + " за "
                + Math.max(1, Math.round((time - prevTime) / 60_000.0)) + " мин");
        eAge.setText(!have ? "нет данных"
                : (ageMin == 0 ? "только что" : ageMin + " мин назад")
                  + " · " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time)));

        // Низкий сахар — точка пульсирует.
        boolean alarm = have && !stale && mgdl < Store.low(this);
        if (alarm && pulse == null) {
            pulse = ObjectAnimator.ofFloat(dot, "alpha", 1f, 0.15f);
            pulse.setDuration(600);
            pulse.setRepeatMode(ValueAnimator.REVERSE);
            pulse.setRepeatCount(ValueAnimator.INFINITE);
            pulse.start();
        } else if (!alarm && pulse != null) {
            pulse.cancel();
            pulse = null;
            dot.setAlpha(1f);
        }

        // Подогнать ширину капсулы под новый текст.
        if (sizeAnim == null || !sizeAnim.isRunning()) {
            int[] t = targetSize(isExpanded);
            boolean first = pill.getLayoutParams().width == dp(120) && !isExpanded;
            animateSize(t[0], t[1], isExpanded ? dp(30) : t[1] / 2f, first ? 0 : 250);
        }
    }

    // ---------------------------------------------------------------- notification

    private void updateNotification(boolean have, String value, String arrow, float deg,
                                    boolean twin, int color, String sub, long time) {
        String key = have + value + arrow + deg + twin + color + sub + time + Store.unit(this);
        if (key.equals(lastNotifText)) return;
        lastNotifText = key;
        getSystemService(NotificationManager.class).notify(NOTIF_ID, LockNotifier.build(this,
                have, value, Store.unit(this), arrow, deg, twin, color, sub, time));
    }

    // ---------------------------------------------------------------- utils

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(ui);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * Store.scale(this) / 100f);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    /** Открыть JugglucoNG (если установлено несколько Juggluco — предпочитаем «NG»). */
    private boolean openJuggluco() {
        String pkg = jugglucoPackage(this);
        if (pkg == null) return false;
        Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Пакет JugglucoNG (если установлено несколько Juggluco — предпочитаем «NG»), или null. */
    static String jugglucoPackage(Context c) {
        android.content.pm.PackageManager pm = c.getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String best = null;
        for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            String pkg = ri.activityInfo.packageName;
            String label = String.valueOf(ri.loadLabel(pm));
            boolean jug = HiderService.isJuggluco(pkg) || label.toLowerCase().contains("juggluco");
            if (!jug) continue;
            if (best == null || label.toUpperCase().contains("NG") || pkg.toLowerCase().contains("ng")) {
                best = pkg;
            }
        }
        return best;
    }

    private int pillH() { return dp(Store.height(this)); }

    /** dp с учётом настройки «Размер текста и стрелок». */
    private int sdp(float v) { return dp(v * Store.scale(this) / 100f); }

    private final Runnable rebuilder = new Runnable() {
        @Override public void run() { if (root != null) rebuildOverlay(); }
    };

    private void rebuildOverlay() {
        if (sizeAnim != null) sizeAnim.cancel();
        if (pulse != null) { pulse.cancel(); pulse = null; }
        handler.removeCallbacks(collapser);
        isExpanded = false;
        try { wmUsed.removeView(root); } catch (RuntimeException ignored) {}
        root = null;
        pill = null;
        addOverlay();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
