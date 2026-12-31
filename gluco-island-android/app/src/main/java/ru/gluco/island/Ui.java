package ru.gluco.island;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;

/** Палитра, шрифты и собственные виды экрана настроек. */
final class Ui {
    static final int BG = 0xFF0A0C10;
    static final int CARD = 0xFF14171D;
    static final int CARD_STROKE = 0xFF20242C;
    static final int TEXT = 0xFFF2F4F8;
    static final int TEXT2 = 0xFF9AA3B2;
    static final int TEXT3 = 0xFF5E6675;
    static final int ACCENT = 0xFF8EA2FF;
    static final int LOW = 0xFFFF453A;
    static final int OK = 0xFF30D158;
    static final int WARN = 0xFFFFB020;

    static final Typeface NUM = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    /** Фон с откликом на нажатие. */
    static Drawable ripple(Drawable content, float radiusPx) {
        return new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), content,
                round(Color.WHITE, radiusPx));
    }

    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    // ------------------------------------------------------------------ шкала диапазона

    /** Горизонтальная шкала: низкий / цель / высокий и маркер текущего значения. */
    static class RangeBar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float low = 70, high = 180, value = Float.NaN;
        private static final float MIN = 40, MAX = 300;

        RangeBar(Context c) { super(c); }

        void set(float lowMg, float highMg, float valueMg) {
            low = lowMg; high = highMg; value = valueMg;
            invalidate();
        }

        private float x(float mg) {
            float pad = getHeight() / 2f;
            float f = (Math.max(MIN, Math.min(MAX, mg)) - MIN) / (MAX - MIN);
            return pad + f * (getWidth() - 2 * pad);
        }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), cy = h / 2f, t = dp(getContext(), 6);
            float l = x(MIN), r = x(MAX), xl = x(low), xh = x(high);
            p.setStyle(Paint.Style.FILL);
            p.setColor(alpha(LOW, 0xCC));
            c.drawRoundRect(new RectF(l, cy - t / 2, xl, cy + t / 2), t, t, p);
            p.setColor(alpha(OK, 0xCC));
            c.drawRect(xl + dp(getContext(), 2), cy - t / 2, xh - dp(getContext(), 2), cy + t / 2, p);
            p.setColor(alpha(WARN, 0xCC));
            c.drawRoundRect(new RectF(xh, cy - t / 2, r, cy + t / 2), t, t, p);
            if (!Float.isNaN(value)) {
                float xv = x(value), rad = h / 2f - dp(getContext(), 1);
                p.setColor(BG);
                c.drawCircle(xv, cy, rad, p);
                p.setColor(Color.WHITE);
                c.drawCircle(xv, cy, rad - dp(getContext(), 3), p);
            }
        }
    }

    // ------------------------------------------------------------------ предпросмотр острова

    /**
     * Верх телефона в натуральную величину: строка состояния, глазок камеры и капсула
     * с текущими настройками размеров — меняется вместе с ползунками.
     */
    static class IslandPreview extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        private String value = "6.4", age = "2′";
        private float deg = 45f;
        private boolean twin = false;
        private int color = OK;
        private final ArrowView arrow;

        IslandPreview(Context c) {
            super(c);
            arrow = new ArrowView(c);
            t.setColor(Color.WHITE);
        }

        void set(String value, String age, float deg, boolean twin, int color) {
            this.value = value; this.age = age; this.deg = deg; this.twin = twin; this.color = color;
            invalidate();
        }

        @Override protected void onMeasure(int w, int h) {
            int height = dp(getContext(), 20 + Store.offsetY(getContext())
                    + Math.max(Store.height(getContext()), 24) + 8);
            setMeasuredDimension(MeasureSpec.getSize(w), height);
        }

        @Override protected void onDraw(Canvas c) {
            Context ctx = getContext();
            float w = getWidth(), h = getHeight();
            float d = ctx.getResources().getDisplayMetrics().density;
            float sc = Store.scale(ctx) / 100f;

            // «Экран»: обои-градиент со скруглёнными верхними углами.
            p.setShader(new LinearGradient(0, 0, w, h, 0xFF2A2F55, 0xFF14313A, Shader.TileMode.CLAMP));
            c.drawRoundRect(new RectF(0, 0, w, h), 18 * d, 18 * d, p);
            p.setShader(null);

            // Строка состояния.
            t.setTypeface(MEDIUM);
            t.setTextSize(13 * d);
            t.setTextAlign(Paint.Align.LEFT);
            c.drawText("12:30", 22 * d, 22 * d, t);
            p.setColor(Color.WHITE);
            for (int i = 0; i < 4; i++) {                       // уровень сигнала
                float bx = w - (62 - i * 4) * d;
                c.drawRoundRect(new RectF(bx, (20 - i * 2.4f) * d, bx + 2.6f * d, 23 * d), d, d, p);
            }
            c.drawRoundRect(new RectF(w - 40 * d, 12.5f * d, w - 20 * d, 23 * d), 3 * d, 3 * d, p);

            // Капсула.
            float ph = Store.height(ctx) * d, pad = Store.padding(ctx) * d;
            float gap = Store.cameraGap(ctx) * d;
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            t.setTextSize(15 * sc * d);
            float vw = t.measureText(value);
            Paint ta = new Paint(t);
            ta.setTypeface(Typeface.DEFAULT);
            ta.setTextSize(12 * sc * d);
            float aw = ta.measureText(age);
            float dot = 8 * sc * d, arr = Float.isNaN(deg) ? 0 : 20 * sc * d;
            float pw = pad * 2 + dot + 6 * d + vw + gap + arr + 5 * d + aw;
            float top = Store.offsetY(ctx) * d, cx = w / 2f, cy = top + ph / 2f;
            RectF pill = new RectF(cx - pw / 2, top, cx + pw / 2, top + ph);
            p.setColor(Color.BLACK);
            c.drawRoundRect(pill, ph / 2, ph / 2, p);

            // Глазок камеры — в центре промежутка.
            float x = pill.left + pad;
            p.setColor(color);
            c.drawCircle(x + dot / 2, cy, dot / 2, p);
            x += dot + 6 * d;
            Paint.FontMetrics fm = t.getFontMetrics();
            c.drawText(value, x, cy - (fm.ascent + fm.descent) / 2, t);
            x += vw;
            float camR = Math.min(ph * 0.32f, 7 * d);
            p.setColor(0xFF1C1C22);
            c.drawCircle(x + gap / 2, cy, camR, p);
            p.setColor(0xFF2E3550);
            c.drawCircle(x + gap / 2 - camR * 0.25f, cy - camR * 0.25f, camR * 0.35f, p);
            x += gap;
            if (arr > 0) {
                arrow.set(true, deg, twin, color);
                arrow.layout(0, 0, Math.round(arr), Math.round(arr));
                c.save();
                c.translate(x, cy - arr / 2);
                arrow.draw(c);
                c.restore();
            }
            x += arr + 5 * d;
            ta.setColor(0xFFA0A0A0);
            Paint.FontMetrics fa = ta.getFontMetrics();
            c.drawText(age, x, cy - (fa.ascent + fa.descent) / 2, ta);
        }
    }

    private Ui() {}
}
