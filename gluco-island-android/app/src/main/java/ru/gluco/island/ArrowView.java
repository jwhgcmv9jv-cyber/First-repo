package ru.gluco.island;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Цветная стрелка тренда, повёрнутая на угол как в GlucoDataHandler:
 * +90° — вверх, 0° — горизонтально, −90° — вниз. При резком изменении — двойная.
 */
class ArrowView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float degrees = 0f;
    private boolean twin = false;
    private boolean has = false;

    ArrowView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
    }

    void set(boolean has, float degrees, boolean twin, int color) {
        this.has = has;
        this.degrees = degrees;
        this.twin = twin;
        paint.setColor(color);
        setVisibility(has ? VISIBLE : GONE);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!has) return;
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        c.save();
        c.translate(w / 2f, h / 2f);
        c.rotate(-degrees);                       // канва вращается по часовой
        float L = s * 0.44f, head = s * 0.30f, shaft = s * 0.09f;
        drawArrow(c, -L, L, head, shaft);
        if (twin) drawArrow(c, -L, L - head * 0.85f, head, 0); // второй наконечник
        c.restore();
    }

    private void drawArrow(Canvas c, float x0, float tip, float head, float shaft) {
        path.reset();
        if (shaft > 0) {
            path.addRect(x0, -shaft, tip - head * 0.8f, shaft, Path.Direction.CW);
        }
        path.moveTo(tip, 0);
        path.lineTo(tip - head, -head * 0.8f);
        path.lineTo(tip - head * 0.75f, 0);
        path.lineTo(tip - head, head * 0.8f);
        path.close();
        c.drawPath(path, paint);
    }
}
