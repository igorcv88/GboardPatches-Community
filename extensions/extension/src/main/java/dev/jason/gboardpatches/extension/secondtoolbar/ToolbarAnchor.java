package dev.jason.gboardpatches.extension.secondtoolbar;

import dev.jason.gboardpatches.extension.quicktoolbar.QuickToolbar1803Runtime;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** Leaves Gboard's child order, drawable, touch handlers and layout parameters intact. */
final class ToolbarAnchor {
    /**
     * The control sits beside the scrolling surface, so it carries the same header-area theme token:
     * the panel-opacity runtime then treats its fill exactly like the rest of the toolbar row.
     */
    static final String FIXED = "community.fixed.collapse.keyboard-header-area";
    private View nativeIcon;
    private View accessible;
    private float alpha;
    private int importance;
    private ImageView arrow;
    private final int[] origin = new int[2];
    private final int[] location = new int[2];

    static View find(View root) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        View key = QuickToolbar1803Runtime.headerMenuKey(root);
        return key != null ? key : findTaggedIcon(root);
    }

    private static View findTaggedIcon(View root) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        if (root.getTag() instanceof String tag && (tag.equals(".access-point-menu-icon")
                || tag.startsWith(".access-point-menu-icon."))) return root;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View match = findTaggedIcon(group.getChildAt(i));
                if (match != null) return match;
            }
        }
        return null;
    }

    static void describe(View view, String label) {
        view.setContentDescription(label);
        if (Build.VERSION.SDK_INT >= 26) view.setTooltipText(label);
    }

    static ImageView control(View source, boolean up, int size, int tint) {
        ImageView button = new ImageView(source.getContext());
        button.setScaleType(ImageView.ScaleType.CENTER);
        ToolbarGlyph glyph = new ToolbarGlyph(false, up);
        glyph.size = size;
        button.setImageDrawable(glyph);
        button.setColorFilter(tint);
        button.setFocusable(true);
        return button;
    }

    void restore() {
        if (nativeIcon != null) {
            nativeIcon.setAlpha(alpha);
            accessible.setImportantForAccessibility(importance);
            nativeIcon = accessible = null;
        }
        if (arrow != null) {
            arrow.setOnClickListener(null);
            if (arrow.getParent() instanceof ViewGroup parent) parent.removeView(arrow);
            arrow = null;
        }
    }

    boolean replace(View icon, View header, int size, int tint, boolean up, Runnable expand) {
        View root = header.getRootView();
        View area = root.findViewById(android.R.id.inputArea);
        FrameLayout layer = area instanceof FrameLayout frame ? frame
                : root instanceof FrameLayout decor ? decor : null;
        if (layer == null || icon == null || icon.getWidth() <= 0 || header.getHeight() <= 0) {
            restore();
            return false;
        }
        if (nativeIcon != icon || arrow == null || arrow.getParent() != layer) {
            restore();
            nativeIcon = icon;
            alpha = icon.getAlpha();
            accessible = icon;
            for (View v = icon; v != header && v.getParent() instanceof View; v = (View) v.getParent()) {
                if (v.isClickable()) {
                    accessible = v;
                    break;
                }
            }
            importance = accessible.getImportantForAccessibility();
            arrow = control(icon, up, size, tint);
            describe(arrow, "Expand second toolbar");
            arrow.setOnClickListener(v -> { if (v == arrow) expand.run(); });
            layer.addView(arrow, new FrameLayout.LayoutParams(1, 1, Gravity.LEFT | Gravity.TOP));
        }
        icon.setAlpha(0f);
        accessible.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        icon.getLocationInWindow(location);
        layer.getLocationInWindow(origin);
        int width = icon.getWidth() >= header.getHeight() / 2 ? icon.getWidth() : header.getHeight();
        int height = header.getHeight();
        ViewGroup.LayoutParams lp = arrow.getLayoutParams();
        if (lp.width != width || lp.height != height) {
            lp.width = width;
            lp.height = height;
            arrow.setLayoutParams(lp);
        }
        arrow.setTranslationX(location[0] - origin[0] - layer.getPaddingLeft() + (icon.getWidth() - width) / 2f);
        arrow.setTranslationY(location[1] - origin[1] - layer.getPaddingTop() + (icon.getHeight() - height) / 2f);
        arrow.setColorFilter(tint);
        return true;
    }
}
