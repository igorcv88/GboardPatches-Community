package dev.jason.gboardpatches.extension.clipboard;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/** A vector action inside the same circular background as the native clipboard actions.
 * InputView's touch interceptor precedes child dispatch; search gestures are handled there,
 * using its local coordinate space. Other keyboard touches remain entirely native. */
public final class ClipboardSearchUiAdapter implements AutoCloseable {
    final ImageButton search;
    private final ViewGroup actions;
    private final ClipboardControlSkin skin;
    private final boolean clipChildren, clipPadding;
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener align = this::alignToPeers;
    private boolean closed, captured, cancelled;
    private int pointer = -1;

    public ClipboardSearchUiAdapter(ViewGroup actions, Runnable onSearch) {
        this.actions = actions;
        Context context = actions.getContext();
        // No imageButtonStyle: its framework tint state would overwrite Gboard's skin
        // on background assignment and pressed-state updates. Appearance comes from Edit.
        search = new ImageButton(context, null, 0);
        TypedArray colors = context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary});
        int color;
        try { color = colors.getColor(0, 0xffdadce0); } finally { colors.recycle(); }
        search.setImageDrawable(new SearchIcon(color, Math.round(20 * context.getResources().getDisplayMetrics().density)));
        search.setContentDescription("Search clipboard");
        search.setBackgroundColor(Color.TRANSPARENT);
        search.setPadding(0, 0, 0, 0);
        search.setMinimumWidth(0); search.setMinimumHeight(0);
        search.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        search.setOnClickListener(v -> { if (!closed) onSearch.run(); });
        clipChildren = actions.getClipChildren(); clipPadding = actions.getClipToPadding();
        actions.setClipChildren(false); actions.setClipToPadding(false);
        // Next to the native controls; a select-all control, when present, sits to its left.
        actions.addView(search, ClipboardControlSkin.firstNativeIndex(actions), new LinearLayout.LayoutParams(
                Math.round(40 * context.getResources().getDisplayMetrics().density), -1));
        skin = new ClipboardControlSkin(search, actions);
        actions.getViewTreeObserver().addOnGlobalLayoutListener(align);
    }

    /** Uses the rendered peer size/position, including native keyboard scaling and hidden keys. */
    void alignToPeers() {
        if (closed) return;
        ClipboardControlSkin.Peer peer = skin.measure();
        if (peer == null) return;
        // The skin copies the native tint, glyph size and disc, and reserves the peer's slot in the row.
        skin.apply(peer);
        int width = peer.width, height = peer.height;
        int right = peer.view.getLeft() - peer.gap, top = peer.view.getTop();
        if (search.getLeft() != right - width || search.getTop() != top
                || search.getWidth() != width || search.getHeight() != height) {
            search.layout(right - width, top, right, top + height);
        }
    }

    /** Color of the disc behind the lens, as the native Edit control renders it. */
    int controlColor() { return skin.controlColor(); }
    int iconColor() { return skin.iconColor(); }
    int controlSize() { return search.getHeight(); }
    /** Composited header backdrop behind the disc, as last evaluated. */
    int backdropColor() { return skin.backdropColor(); }

    private boolean contains(View source, MotionEvent event) {
        if (!attached() || !search.isShown() || !search.isEnabled() || !search.isAttachedToWindow()
                || search.getWidth() <= 0 || search.getHeight() <= 0) return false;
        if (!(source instanceof ViewGroup viewport)) return false;
        View ancestor = search;
        while (ancestor != source) {
            android.view.ViewParent parent = ancestor.getParent();
            if (!(parent instanceof View view)) return false;
            ancestor = view;
        }
        if (!search.getGlobalVisibleRect(new Rect())) return false;
        Rect target = new Rect(0, 0, search.getWidth(), search.getHeight());
        // Stay entirely in the same hierarchy as InputView's local MotionEvent. No raw,
        // screen, window or root-relative coordinate arithmetic is needed.
        viewport.offsetDescendantRectToMyCoords(search, target);
        if (!target.intersect(0, 0, viewport.getWidth(), viewport.getHeight())) return false;
        return target.contains((int) event.getX(), (int) event.getY());
    }

    /** Consumes only a gesture started on search. Stock keys and drags are otherwise untouched. */
    boolean dispatchTouch(View keyboard, MotionEvent event) {
        if (closed || keyboard == null || event == null || keyboard.getRootView() != search.getRootView()) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            captured = event.getPointerCount() == 1 && contains(keyboard, event);
            cancelled = false;
            pointer = captured ? event.getPointerId(0) : -1;
            if (captured) {
                search.setPressed(true);
                android.util.Log.i("GboardPatches", "Clipboard search r12: touch-captured");
            }
            return captured;
        }
        if (!captured) return false;
        if (action == MotionEvent.ACTION_POINTER_DOWN || event.findPointerIndex(pointer) < 0) cancelled = true;
        if (action == MotionEvent.ACTION_MOVE && !contains(keyboard, event)) cancelled = true;
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            boolean click = action == MotionEvent.ACTION_UP && !cancelled && contains(keyboard, event);
            captured = false; pointer = -1; search.setPressed(false);
            if (click) search.performClick();
        }
        return true;
    }

    @Override public void close() {
        if (closed) return;
        closed = true; captured = false; search.setPressed(false);
        if (actions.getViewTreeObserver().isAlive()) actions.getViewTreeObserver().removeOnGlobalLayoutListener(align);
        actions.removeView(search);
        skin.release();
        actions.setClipChildren(clipChildren); actions.setClipToPadding(clipPadding);
    }

    boolean attached() { return !closed && search.getParent() == actions; }

    static final class SearchIcon extends ClipboardControlSkin.Glyph {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int size;
        private ColorFilter sampledFilter;
        private int sampledBase, sampledColor;
        SearchIcon(int color, int size) {
            this.size = size; paint.setColor(color); paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public boolean size(int value) {
            if (value <= 0 || value == size) return false;
            size = value; invalidateSelf(); return true;
        }
        @Override public void color(int color) {
            if (paint.getColor() != color || paint.getColorFilter() != null) {
                paint.setColor(color); paint.setColorFilter(null); invalidateSelf();
            }
        }
        @Override public int foreground() {
            ColorFilter filter = paint.getColorFilter();
            if (filter == null) return paint.getColor();
            if (filter == sampledFilter && sampledBase == paint.getColor()) return sampledColor;
            // ColorFilter exposes no public color getter. Sample its rendered result using
            // public graphics APIs; do not depend on hidden PorterDuff implementation fields.
            android.graphics.Bitmap pixel = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
            try {
                Paint fill = new Paint(paint); fill.setStyle(Paint.Style.FILL);
                new Canvas(pixel).drawRect(0, 0, 1, 1, fill);
                int color = pixel.getPixel(0, 0);
                sampledFilter = filter; sampledBase = paint.getColor();
                sampledColor = Color.alpha(color) > 0 ? color : paint.getColor();
                return sampledColor;
            } finally { pixel.recycle(); }
        }
        public int getIntrinsicWidth() { return size; }
        public int getIntrinsicHeight() { return size; }
        public void draw(Canvas canvas) {
            Rect b = getBounds(); float unit = Math.min(b.width(), b.height()) / 24f;
            float left = b.exactCenterX() - 12 * unit, top = b.exactCenterY() - 12 * unit;
            paint.setStrokeWidth(2 * unit);
            canvas.drawCircle(left + 10.5f * unit, top + 10.5f * unit, 6.5f * unit, paint);
            canvas.drawLine(left + 15.2f * unit, top + 15.2f * unit, left + 20 * unit, top + 20 * unit, paint);
        }
        public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
