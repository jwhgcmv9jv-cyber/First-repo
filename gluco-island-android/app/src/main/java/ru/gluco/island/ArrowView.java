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
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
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
        float s = Math.min(getWidth(), getHeight());
        paint.setStrokeWidth(s * (twin ? 0.09f : 0.12f));
        c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.rotate(-degrees);                       // канва вращается по часовой
        if (twin) {                               // две параллельные стрелки, как ⇈
            drawArrow(c, -s * 0.24f, s * 0.34f, s * 0.15f);
            drawArrow(c, s * 0.24f, s * 0.34f, s * 0.15f);
        } else {
            drawArrow(c, 0, s * 0.36f, s * 0.26f);
        }
        c.restore();
    }

    private void drawArrow(Canvas c, float y, float half, float head) {
        path.reset();
        path.moveTo(-half, y);
        path.lineTo(half, y);
        path.moveTo(half - head, y - head);
        path.lineTo(half, y);
        path.lineTo(half - head, y + head);
        c.drawPath(path, paint);
    }
}
