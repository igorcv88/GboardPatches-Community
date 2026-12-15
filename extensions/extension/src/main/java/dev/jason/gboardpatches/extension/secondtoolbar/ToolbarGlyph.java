package dev.jason.gboardpatches.extension.secondtoolbar;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Geometry survives a uniform SRC_IN tint, including on OEM themes. */
final class ToolbarGlyph extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    int size = 24;
    private final Path path = new Path();

    ToolbarGlyph(boolean star, boolean filledOrUp) {
        paint.setColor(Color.WHITE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(star ? 1.8f : 2.5f);
        paint.setStyle(star && filledOrUp ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
        if (star) {
            for (int i = 0; i < 10; i++) {
                double angle = Math.PI * i / 5;
                float radius = i % 2 == 0 ? 10 : 4.8f;
                float x = 12 + radius * (float) Math.sin(angle);
                float y = 12 - radius * (float) Math.cos(angle);
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.close();
        } else {
            int dy = filledOrUp ? 3 : -3;
            path.moveTo(5, 12 + dy);
            path.lineTo(12, 12 - dy);
            path.lineTo(19, 12 + dy);
        }
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        canvas.save();
        canvas.translate(b.left, b.top);
        canvas.scale(b.width() / 24f, b.height() / 24f);
        canvas.drawPath(path, paint);
        canvas.restore();
    }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
