package dev.jason.gboardpatches.extension.clipboard;

import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The one visual skin for controls this module adds to the native clipboard action row.
 *
 * <p>Every injected control (search, select all) is painted from the live native controls
 * around it instead of from its own constants: the disc is the color the native background
 * actually renders, the glyph takes the native glyph's tint and size, press feedback is a
 * translucent overlay shaped like the disc, and the control reserves the same width, height
 * and gap as a native peer in the row. Controls added here are never used as a peer or
 * template, so they cannot copy each other.
 */
public final class ClipboardControlSkin {
    /**
     * Native Edit control in its two panel layouts: the template whose glyph, tint and disc the
     * injected controls copy. Only a visible Edit control is used; otherwise the nearest native peer.
     */
    private static final int[] EDIT_TEMPLATE_IDS = {0x7f0b04e0, 0x7f0b04df};

    private static final Set<View> OWNED = Collections.newSetFromMap(new WeakHashMap<>());

    /** Marks a view as injected by this module, so it is skipped as a peer or template. */
    public static void own(View control) {
        synchronized (OWNED) { OWNED.add(control); }
    }

    public static void disown(View control) {
        synchronized (OWNED) { OWNED.remove(control); }
    }

    public static boolean owns(View control) {
        synchronized (OWNED) { return OWNED.contains(control); }
    }

    /** Index of the first native (not injected) child, i.e. where an injected control belongs. */
    public static int firstNativeIndex(ViewGroup row) {
        for (int i = 0; i < row.getChildCount(); i++) if (!owns(row.getChildAt(i))) return i;
        return row.getChildCount();
    }

    /** A glyph the skin can tint and size; the only drawable an injected control may show. */
    public abstract static class Glyph extends Drawable {
        public abstract boolean size(int value);
        public abstract void color(int color);
        public abstract int foreground();
    }

    /** A framework or app drawable shown as a skin glyph (tinted and sized like the native one). */
    public static final class ResourceGlyph extends Glyph {
        private final Drawable source;
        private int size, color = Color.WHITE;

        public ResourceGlyph(Drawable source, int size) {
            this.source = source == null ? null : source.mutate();
            this.size = size;
            if (this.source != null) this.source.setTint(color);
        }
        @Override public boolean size(int value) {
            if (value <= 0 || value == size) return false;
            size = value; invalidateSelf(); return true;
        }
        @Override public void color(int value) {
            if (value == color && source != null && source.getColorFilter() != null) return;
            color = value;
            if (source != null) { source.setColorFilter(null); source.setTint(value); }
            invalidateSelf();
        }
        @Override public int foreground() { return color; }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void draw(Canvas canvas) {
            if (source == null) return;
            Rect b = getBounds();
            int side = Math.min(b.width(), b.height());
            int left = b.centerX() - side / 2, top = b.centerY() - side / 2;
            source.setBounds(left, top, left + side, top + side);
            source.draw(canvas);
        }
        @Override public void setAlpha(int alpha) { if (source != null) source.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) {
            if (source != null) source.setColorFilter(filter); invalidateSelf();
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Size and position of the native peer the control is laid out against. */
    static final class Peer {
        final View view, template;
        final int width, height, gap;
        Peer(View view, View template, int width, int height, int gap) {
            this.view = view; this.template = template;
            this.width = width; this.height = height; this.gap = gap;
        }
    }

    private final ImageButton button;
    private final ViewGroup row;
    private Drawable nativeBackgroundSource;
    private final Rect backgroundBounds = new Rect();
    private int backgroundWidth, backgroundHeight, backgroundState, controlColor, backdropColor;
    private final java.util.Map<Drawable, Boolean> paintedBackgrounds = new java.util.WeakHashMap<>();
    private java.lang.ref.WeakReference<Drawable> renderedGlyph = new java.lang.ref.WeakReference<>(null);
    private int renderedGlyphState;
    private Integer renderedGlyphColor;

    /** {@code button} must already be a child of {@code row} and show a {@link Glyph}. */
    public ClipboardControlSkin(ImageButton button, ViewGroup row) {
        this.button = button;
        this.row = row;
        own(button);
    }

    public void release() {
        disown(button);
    }

    /** Disc color as the native control renders it, as last evaluated. */
    int controlColor() { return controlColor; }
    int iconColor() { return glyph().foreground(); }
    /** Composited header backdrop behind the disc, as last evaluated. */
    int backdropColor() { return backdropColor; }

    private Glyph glyph() { return (Glyph) button.getDrawable(); }

    /** The rendered native peer: the left-most visible native control, with its template. Null before first layout. */
    Peer measure() {
        View peer = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (owns(child) || child.getVisibility() != View.VISIBLE || child.getWidth() <= 0 || child.getHeight() <= 0) continue;
            if (peer == null || child.getLeft() < peer.getLeft()) peer = child;
        }
        if (peer == null) return null;
        View edit = null;
        for (int id : EDIT_TEMPLATE_IDS) {
            edit = row.findViewById(id);
            if (edit != null && edit.isShown()) break;
        }
        View template = edit != null && edit.isShown() ? edit : peer;
        traceTemplate(template, template == peer);
        return new Peer(peer, template, peer.getWidth(), peer.getHeight(), nativeGap(peer));
    }

    private java.lang.ref.WeakReference<View> tracedTemplate = new java.lang.ref.WeakReference<>(null);

    /**
     * One line when the template changes, so a device check can confirm the Edit ids still name
     * the Edit control in each mode. Resource entry names only; no clipboard content.
     */
    private void traceTemplate(View template, boolean fallbackToPeer) {
        if (tracedTemplate.get() == template) return;
        tracedTemplate = new java.lang.ref.WeakReference<>(template);
        String name = "no-id";
        try {
            if (template.getId() != View.NO_ID) name = row.getResources().getResourceEntryName(template.getId());
        } catch (RuntimeException unnamed) { name = "unnamed"; }
        android.util.Log.i("GboardPatches", "Clipboard control skin template: "
                + (fallbackToPeer ? "peer " : "edit ") + name + " " + template.getClass().getSimpleName());
    }

    /** Physical edge gap of the nearest two native controls, already scaled by Gboard. */
    private int nativeGap(View first) {
        View next = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (owns(child) || child == first || child.getVisibility() != View.VISIBLE
                    || child.getWidth() <= 0 || child.getHeight() <= 0 || child.getLeft() < first.getRight()) continue;
            if (next == null || child.getLeft() < next.getLeft()) next = child;
        }
        if (next != null) return next.getLeft() - first.getRight();
        if (first.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins)
            return Math.max(0, margins.leftMargin + margins.rightMargin);
        return 0;
    }

    /**
     * For a control the row lays out itself: measure the native peer and apply the skin.
     * A no-op until a native peer has been laid out.
     */
    public void align() {
        Peer peer = measure();
        if (peer != null) apply(peer);
    }

    /** Paints the control from the native template and reserves a native-sized slot in the row. */
    void apply(Peer peer) {
        copyNativeTint(peer.template);
        copyGlyphSize(peer.template);
        reserveSlot(peer);
        copyNativeBackground(peer.template);
    }

    /**
     * Width, height and trailing gap of the native peer become the control's own layout, so the
     * row grows to hold it instead of the control overlapping what is to its left.
     */
    private void reserveSlot(Peer peer) {
        if (!(button.getLayoutParams() instanceof LinearLayout.LayoutParams params)) return;
        ViewGroup.LayoutParams nativeParams = peer.view.getLayoutParams();
        int gravity = nativeParams instanceof LinearLayout.LayoutParams linear ? linear.gravity : params.gravity;
        int top = nativeParams instanceof ViewGroup.MarginLayoutParams margins ? margins.topMargin : 0;
        int bottom = nativeParams instanceof ViewGroup.MarginLayoutParams margins ? margins.bottomMargin : 0;
        if (params.width == peer.width && params.height == peer.height && params.rightMargin == peer.gap
                && params.leftMargin == 0 && params.topMargin == top && params.bottomMargin == bottom
                && params.gravity == gravity) return;
        params.width = peer.width; params.height = peer.height;
        params.leftMargin = 0; params.rightMargin = peer.gap;
        params.topMargin = top; params.bottomMargin = bottom;
        params.gravity = gravity;
        button.setLayoutParams(params);
    }

    /**
     * Previous builds cloned the native drawable via ConstantState and replayed its runtime
     * tint/filter/alpha/foreground. Gboard's gray disc is a white asset made translucent gray
     * at runtime; every property the replay missed (tint evaluated against the search
     * button's state set instead of the key's, runtime paint color, a cloned highlight)
     * produced an opaque white disc, and the white lens vanished on it. The disc is now
     * built from the color the live native background actually renders, in its own state.
     */
    private void copyNativeBackground(View peer) {
        View backgroundView = findBackground(peer);
        Drawable source = backgroundView == null ? null : backgroundView.getBackground();
        int foreground = glyph().foreground();
        float alpha = backgroundView == null ? 1f : ClipboardNativeSkin.alpha(backgroundView, peer);
        int state = 31 * (source == null ? 0 : java.util.Arrays.hashCode(backgroundView.getDrawableState())) + foreground;
        if (source != null) state = 31 * (31 * state + source.getAlpha() + Float.floatToIntBits(alpha))
                + backgroundView.getWidth() * 8191 + backgroundView.getHeight();
        if (nativeBackgroundSource == source && backgroundWidth == peer.getWidth() && backgroundHeight == peer.getHeight()
                && backgroundState == state && button.getBackground() != null) return;
        nativeBackgroundSource = source;
        backgroundWidth = peer.getWidth(); backgroundHeight = peer.getHeight(); backgroundState = state;
        Rect painted = null;
        int color = 0;
        android.graphics.Bitmap bitmap = source == null ? null
                : ClipboardNativeSkin.render(source, backgroundView.getWidth(), backgroundView.getHeight());
        if (bitmap != null) {
            try {
                painted = ClipboardNativeSkin.opaqueBounds(bitmap);
                color = ClipboardNativeSkin.centerColor(bitmap, painted, alpha);
            } finally { bitmap.recycle(); }
            if (backgroundView != peer && peer instanceof ViewGroup group) group.offsetDescendantRectToMyCoords(backgroundView, painted);
        }
        if (painted == null) {
            painted = new Rect(0, 0, peer.getWidth(), peer.getHeight());
            color = ClipboardNativeSkin.withAlpha(foreground, 0x1c);
        }
        // Last guard, on what is actually composited: lens over disc over the header's own
        // backdrop. A disc the lens is not legible on is never accepted.
        int[] at = new int[2];
        peer.getLocationInWindow(at);
        backdropColor = ClipboardNativeSkin.backdrop(row, at[0] + painted.centerX(), at[1] + painted.centerY(), 0);
        color = ClipboardNativeSkin.legibleDisc(foreground, color, backdropColor);
        controlColor = color;
        int diameter = Math.min(painted.width(), painted.height());
        int left = painted.centerX() - diameter / 2, top = painted.centerY() - diameter / 2;
        backgroundBounds.set(left, top, left + diameter, top + diameter);
        int insetRight = Math.max(0, peer.getWidth() - backgroundBounds.right);
        int insetBottom = Math.max(0, peer.getHeight() - backgroundBounds.bottom);
        button.setBackground(new android.graphics.drawable.InsetDrawable(disc(color),
                backgroundBounds.left, backgroundBounds.top, insetRight, insetBottom));
        // Own press feedback, shaped like the disc: a cloned native highlight could cover the lens.
        android.graphics.drawable.StateListDrawable pressed = new android.graphics.drawable.StateListDrawable();
        pressed.addState(new int[]{android.R.attr.state_pressed}, disc(ClipboardNativeSkin.withAlpha(foreground, 0x29)));
        button.setForeground(new android.graphics.drawable.InsetDrawable(pressed,
                backgroundBounds.left, backgroundBounds.top, insetRight, insetBottom));
        button.setPadding(Math.max(0, backgroundBounds.left), Math.max(0, backgroundBounds.top), insetRight, insetBottom);
    }

    private static Drawable disc(int color) {
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(color);
        return circle;
    }

    private View findBackground(View view) {
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0 || child.getHeight() <= 0) continue;
                View found = findBackground(child);
                if (found != null) return found;
            }
        }
        Drawable background = view.getBackground();
        if (background == null || background.getOpacity() == PixelFormat.TRANSPARENT) return null;
        if (background instanceof android.graphics.drawable.ColorDrawable color) return Color.alpha(color.getColor()) > 0 ? view : null;
        Boolean painted = paintedBackgrounds.get(background);
        if (painted == null) {
            android.graphics.Bitmap probe = ClipboardNativeSkin.render(background, view.getWidth(), view.getHeight());
            painted = probe != null;
            if (probe != null) probe.recycle();
            paintedBackgrounds.put(background, painted);
        }
        return painted ? view : null;
    }

    /** Glyph drawn at the size of the native glyph, so both controls look proportional. */
    private void copyGlyphSize(View template) {
        android.widget.ImageView nativeGlyph = glyphView(template);
        int size = nativeGlyph == null ? 0 : ClipboardNativeSkin.glyphSize(nativeGlyph);
        Glyph icon = glyph();
        if (size > 0 && icon.size(size)) { button.setImageDrawable(null); button.setImageDrawable(icon); }
    }

    private static android.widget.ImageView glyphView(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof android.widget.ImageView image && image.getDrawable() != null) return image;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.ImageView found = glyphView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    /** Rendered once per native glyph drawable and state, not on every layout pass. */
    private Integer glyphColor(android.widget.ImageView image) {
        Drawable glyph = image.getDrawable();
        int state = java.util.Arrays.hashCode(image.getDrawableState()) * 31 + image.getImageAlpha();
        if (glyph != null && glyph == renderedGlyph.get() && state == renderedGlyphState) return renderedGlyphColor;
        renderedGlyph = new java.lang.ref.WeakReference<>(glyph);
        renderedGlyphState = state;
        renderedGlyphColor = ClipboardNativeSkin.glyphColor(image);
        return renderedGlyphColor;
    }

    private boolean copyNativeTint(View peer) {
        if (peer instanceof android.widget.ImageView image) {
            Integer rendered = glyphColor(image);
            if (rendered != null) { glyph().color(rendered); return true; }
            android.content.res.ColorStateList tint = image.getImageTintList();
            if (tint != null) {
                button.getDrawable().clearColorFilter();
                glyph().color(tint.getColorForState(image.getDrawableState(), tint.getDefaultColor()));
                return true;
            }
            ColorFilter filter = image.getColorFilter();
            if (filter == null && image.getDrawable() != null) filter = image.getDrawable().getColorFilter();
            if (filter != null) { button.getDrawable().setColorFilter(filter); return true; }
        }
        if (peer instanceof android.widget.TextView text && text.getText().length() > 0) {
            glyph().color(text.getCurrentTextColor()); return true;
        }
        if (peer instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() == View.VISIBLE && copyNativeTint(child)) return true;
            }
        }
        return false;
    }
}
