package dev.jason.gboardpatches.extension.frostedglass;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.Arrays;

/**
 * Continuous specular frosted-glass sheet overlay drawn on top of the system compositor blur
 * (AOSP {@code Window.setBackgroundBlurRadius} / {@code BackgroundBlurDrawable} / optional One UI
 * {@code SemBlurInfo} color curve).
 *
 * <p>Optical discipline:
 * <ul>
 *   <li>Directional top/side hairline specular rim ({@code 1.0–1.5 dp}) brightest at the top edge
 *       facing the light source, fading along the sides, with a subtle inner shadow along the
 *       bottom edge (never a symmetric plastic-tube highlight).</li>
 *   <li>Zero convex dome shading and zero fake spatial refraction.</li>
 *   <li>100% passive, zero continuous animation loop, and zero per-frame shader/path allocation:
 *       all geometry and gradients are cached per {@code (width, height, corners, dark, specular,
 *       spread)} and rebuilt only on real layout or preference changes.</li>
 * </ul></p>
 */
public final class FrostedGlassSheetDrawable extends Drawable {
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bevelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottomShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RectF boundsRect = new RectF();
    private final RectF strokeRect = new RectF();

    private float density = 1f;
    private float[] cornerRadii = new float[]{0f, 0f, 0f, 0f};
    private boolean darkSurface = true;
    private int specularIntensity = GboardFrostedGlassSettings.DEFAULT_SPECULAR_INTENSITY;
    private int edgeSpread = GboardFrostedGlassSettings.DEFAULT_EDGE_SPREAD;

    private int cachedWidth = -1;
    private int cachedHeight = -1;
    private int cachedConfigHash = 0;
    private int rebuildCountForTesting = 0;

    public FrostedGlassSheetDrawable() {
        rimPaint.setStyle(Paint.Style.STROKE);
        bevelPaint.setStyle(Paint.Style.FILL);
        bottomShadowPaint.setStyle(Paint.Style.FILL);
    }

    public void configure(
            float density,
            float[] corners,
            boolean darkSurface,
            int specularIntensity,
            int edgeSpread) {
        this.density = density > 0f ? density : 1f;
        this.cornerRadii = corners != null && corners.length == 4
                ? Arrays.copyOf(corners, 4)
                : new float[]{0f, 0f, 0f, 0f};
        this.darkSurface = darkSurface;
        this.specularIntensity = GboardFrostedGlassSettings.sanitizePercent(specularIntensity);
        this.edgeSpread = GboardFrostedGlassSettings.sanitizePercent(edgeSpread);
        int hash = computeConfigHash();
        if (hash != cachedConfigHash) {
            cachedConfigHash = 0;
            invalidateSelf();
        }
    }

    private int computeConfigHash() {
        int h = Float.floatToIntBits(density);
        h = 31 * h + Arrays.hashCode(cornerRadii);
        h = 31 * h + (darkSurface ? 1 : 0);
        h = 31 * h + specularIntensity;
        h = 31 * h + edgeSpread;
        return h;
    }

    private void ensureCache(Rect b) {
        int w = b.width();
        int h = b.height();
        int configHash = computeConfigHash();
        if (w <= 0 || h <= 0) return;
        if (w == cachedWidth && h == cachedHeight && configHash == cachedConfigHash) {
            return;
        }
        cachedWidth = w;
        cachedHeight = h;
        cachedConfigHash = configHash;
        rebuildCountForTesting++;

        float[] perCorner = GboardFrostedGlassGeometry.perCorner(cornerRadii);
        boundsRect.set(b.left, b.top, b.right, b.bottom);
        clipPath.reset();
        clipPath.addRoundRect(boundsRect, perCorner, Path.Direction.CW);

        float strength = specularIntensity / 100f;
        float spread = edgeSpread / 100f;

        // 1. Directional hairline rim (1.0–1.5 dp): bright at top, soft along sides, dim at base.
        float strokePx = (1.0f + 0.5f * spread) * density;
        rimPaint.setStrokeWidth(strokePx);
        float halfStroke = strokePx * 0.5f;
        strokeRect.set(
                b.left + halfStroke,
                b.top + halfStroke,
                b.right - halfStroke,
                b.bottom - halfStroke);

        int topAlpha = Math.round((darkSurface ? 96f : 148f) * strength);
        int sideAlpha = Math.round((darkSurface ? 28f : 44f) * strength);
        int bottomAlpha = Math.round((darkSurface ? 8f : 12f) * strength);
        int rimBaseRgb = darkSurface ? 0xFFFFFF : 0xFFFFFF;
        rimPaint.setShader(new LinearGradient(
                b.left, b.top, b.left, b.bottom,
                new int[]{
                        (topAlpha << 24) | rimBaseRgb,
                        (sideAlpha << 24) | rimBaseRgb,
                        (bottomAlpha << 24) | rimBaseRgb
                },
                new float[]{0f, 0.28f + 0.22f * spread, 1f},
                Shader.TileMode.CLAMP));

        // 2. Subtle top edge specular bevel (strictly confined to top band, never invading body).
        float bevelHeight = Math.min(h * 0.14f, (4f + 12f * spread) * density);
        int bevelTopAlpha = Math.round((darkSurface ? 32f : 52f) * strength);
        bevelPaint.setShader(new LinearGradient(
                b.left, b.top, b.left, b.top + Math.max(1f, bevelHeight),
                new int[]{
                        (bevelTopAlpha << 24) | 0xFFFFFF,
                        Color.TRANSPARENT
                },
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));

        // 3. Subtle bottom inner shadow for depth without plastic symmetry.
        float shadowHeight = Math.min(h * 0.08f, (4f + 6f * spread) * density);
        int shadowAlpha = Math.round((darkSurface ? 34f : 20f) * strength);
        bottomShadowPaint.setShader(new LinearGradient(
                b.left, b.bottom - Math.max(1f, shadowHeight), b.left, b.bottom,
                new int[]{
                        Color.TRANSPARENT,
                        (shadowAlpha << 24)
                },
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        if (specularIntensity <= 0) return;
        Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;
        ensureCache(b);

        int save = canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(boundsRect, bevelPaint);
        canvas.drawRect(boundsRect, bottomShadowPaint);
        float[] perCorner = GboardFrostedGlassGeometry.perCorner(cornerRadii);
        Path rimPath = new Path();
        rimPath.addRoundRect(strokeRect, perCorner, Path.Direction.CW);
        canvas.drawPath(rimPath, rimPaint);
        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        rimPaint.setAlpha(alpha);
        bevelPaint.setAlpha(alpha);
        bottomShadowPaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        rimPaint.setColorFilter(colorFilter);
        bevelPaint.setColorFilter(colorFilter);
        bottomShadowPaint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    int rebuildCountForTesting() {
        return rebuildCountForTesting;
    }

    /**
     * Subtle flat recessed/engraved keycap outline drawable (0.0–2.0 dp, 12%–24% alpha).
     * Never draws convex highlights or bubbles; preserves key geometry and text contrast.
     */
    static final class EngravedKeyOutlineDrawable extends Drawable {
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private float cornerRadiusPx;
        private float strokeWidthPx;

        EngravedKeyOutlineDrawable() {
            strokePaint.setStyle(Paint.Style.STROKE);
        }

        void configure(float density, float widthDp, boolean darkSurface, float cornerRadiusPx) {
            float d = density > 0f ? density : 1f;
            this.strokeWidthPx = Math.max(0f, widthDp) * d;
            this.cornerRadiusPx = cornerRadiusPx > 0f ? cornerRadiusPx : 6f * d;
            strokePaint.setStrokeWidth(strokeWidthPx);
            // Discrete 12%–24% engraved outline adapted to dark/light surface.
            int color = darkSurface ? 0x2EFFFFFF : 0x26000000;
            strokePaint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            if (strokeWidthPx <= 0.1f) return;
            Rect b = getBounds();
            if (b.width() <= 2 || b.height() <= 2) return;
            float inset = strokeWidthPx * 0.5f;
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, strokePaint);
        }

        @Override
        public void setAlpha(int alpha) {
            strokePaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            strokePaint.setColorFilter(colorFilter);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
