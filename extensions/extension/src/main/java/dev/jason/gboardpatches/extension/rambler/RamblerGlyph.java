package dev.jason.gboardpatches.extension.rambler;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Thin line icons for the recovery button, drawn on a 24-unit grid. */
final class RamblerGlyph extends Drawable {
    enum Shape { MIC, RETRY, INSERT }

    private final Shape shape;
    private final int sizePx;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    RamblerGlyph(Shape shape, int sizePx, int color) {
        this.shape = shape;
        this.sizePx = sizePx;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f);
        if (shape == Shape.MIC) {
            canvas.drawRoundRect(9f, 3f, 15f, 14f, 3f, 3f, paint);
            canvas.drawArc(5.5f, 4.5f, 18.5f, 17.5f, 0f, 180f, false, paint);
            canvas.drawLine(12f, 17.5f, 12f, 21f, paint);
        } else if (shape == Shape.RETRY) {
            canvas.drawArc(5f, 5f, 19f, 19f, -30f, -300f, false, paint);
            canvas.drawLine(18.1f, 8.5f, 18.1f, 4.5f, paint);
            canvas.drawLine(18.1f, 8.5f, 14.1f, 8.5f, paint);
        } else {
            canvas.drawLine(12f, 4f, 12f, 15f, paint);
            canvas.drawLine(7.5f, 10.5f, 12f, 15f, paint);
            canvas.drawLine(16.5f, 10.5f, 12f, 15f, paint);
            canvas.drawLine(6f, 19.5f, 18f, 19.5f, paint);
        }
        canvas.restoreToCount(save);
    }

    @Override public int getIntrinsicWidth() { return sizePx; }
    @Override public int getIntrinsicHeight() { return sizePx; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
