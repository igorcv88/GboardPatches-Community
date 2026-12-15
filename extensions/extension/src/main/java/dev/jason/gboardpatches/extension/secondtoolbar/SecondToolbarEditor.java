package dev.jason.gboardpatches.extension.secondtoolbar;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.jason.gboardpatches.extension.accesspoint.GboardAccessPointContributions1803Runtime;

import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarConfig.*;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarSettings.*;

/** One dialog owns one draft. Only the positive button can publish it. */
final class SecondToolbarEditor extends BaseAdapter {
    private final Context context;
    private final ListView list;
    private final Map<String, CatalogEntry> catalog = new LinkedHashMap<>();
    private final List<String> order;
    private final List<String> available = new ArrayList<>();
    private final Object controller = GboardAccessPointContributions1803Runtime.activeController();
    private GboardAccessPointCatalogBinding binding;
    private String dragging;
    private int dragY;
    private boolean scrollScheduled;
    private View targetRow;
    private final int highlightColor;
    private final Runnable scroll = new Runnable() {
        @Override public void run() {
            scrollScheduled = false;
            if (dragging == null || !list.isAttachedToWindow()) return;
            int direction = dragY < dp(44) ? -1 : dragY > list.getHeight() - dp(44) ? 1 : 0;
            if (direction == 0 || !list.canScrollList(direction)
                    || (direction > 0 && list.getLastVisiblePosition() > order.size())) return;
            list.scrollListBy(direction * dp(5));
            highlight(list.pointToPosition(list.getWidth() / 2, dragY));
            scrollScheduled = true;
            list.postOnAnimation(this);
        }
    };

    SecondToolbarEditor(Context context) {
        this.context = context;
        highlightColor = (new TextView(context).getCurrentTextColor() & 0xffffff) | 0x20000000;
        Snapshot snapshot = read(preferencesOrNull(context));
        order = new ArrayList<>(snapshot.selectedTokens);
        catalog.put(PIN_TOKEN, new CatalogEntry(PIN_TOKEN, "Pin toolbar", 0, ""));
        for (CatalogEntry entry : snapshot.catalog) catalog.put(entry.token, entry);
        // Keep saved actions recoverable even before the IME has refreshed the catalog.
        for (String token : order) catalog.putIfAbsent(token, new CatalogEntry(token, token, 0, ""));
        if (controller != null) {
            try {
                binding = GboardAccessPointCatalogBinding.resolve(controller.getClass().getClassLoader());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Settings may have only the persisted catalog.
            }
        }
        list = new ListView(context);
        list.setDivider(null);
        list.setAdapter(this);
        list.setOnDragListener((v, event) -> onDrag(event));
        rebuild();
    }

    AlertDialog show(Runnable refresh) {
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("Edit buttons")
                .setView(list)
                .setPositiveButton("Save", null)
                .setNeutralButton("Reset", null)
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            order.clear();
            order.addAll(defaultTokens());
            rebuild();
            list.setSelection(0);
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (writeSelectedTokens(context, order)) {
                dialog.dismiss();
                refresh.run();
            } else {
                Toast.makeText(context, "Could not save buttons", Toast.LENGTH_SHORT).show();
            }
        });
        return dialog;
    }

    private void rebuild() {
        available.clear();
        available.addAll(catalog.keySet());
        available.removeAll(order);
        notifyDataSetChanged();
    }

    private void highlight(int position) {
        if (targetRow != null) targetRow.setBackgroundColor(0);
        targetRow = position > 0 && position <= order.size()
                ? list.getChildAt(position - list.getFirstVisiblePosition()) : null;
        if (targetRow != null) targetRow.setBackgroundColor(highlightColor);
    }

    private boolean onDrag(DragEvent event) {
        if (event.getLocalState() != this || dragging == null) return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_LOCATION:
            case DragEvent.ACTION_DROP:
                int y = (int) event.getY();
                int target = list.pointToPosition((int) event.getX(), y);
                boolean valid = target > 0 && target <= order.size();
                if (event.getAction() == DragEvent.ACTION_DROP) {
                    if (valid) move(dragging, target - 1);
                    return valid;
                }
                highlight(target);
                dragY = y;
                if (!scrollScheduled) {
                    scrollScheduled = true;
                    list.postOnAnimation(scroll);
                }
                break;
            case DragEvent.ACTION_DRAG_EXITED:
            case DragEvent.ACTION_DRAG_ENDED:
                list.removeCallbacks(scroll);
                scrollScheduled = false;
                highlight(-1);
                if (event.getAction() == DragEvent.ACTION_DRAG_ENDED) dragging = null;
                break;
        }
        return true;
    }

    void move(String token, int target) {
        if (target < 0 || target >= order.size() || !order.remove(token)) return;
        order.add(target, token);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return 2 + order.size() + available.size(); }
    @Override public long getItemId(int position) { return position; }
    @Override public boolean areAllItemsEnabled() { return false; }
    @Override public boolean isEnabled(int position) { return getItem(position) != null; }

    @Override public String getItem(int position) {
        if (position == 0 || position == order.size() + 1) return null;
        return position <= order.size() ? order.get(position - 1)
                : available.get(position - order.size() - 2);
    }

    @Override public View getView(int position, View recycled, ViewGroup parent) {
        String token = getItem(position);
        boolean full = order.size() >= MAX_SELECTED_TOKENS;
        if (token == null) {
            TextView heading = new TextView(context);
            heading.setText(position == 0 ? "Selected · " + order.size() + " / " + MAX_SELECTED_TOKENS
                    : full ? "Available · Remove a button to add another" : "Available");
            heading.setPadding(dp(20), dp(14), dp(16), dp(8));
            heading.setTextSize(13);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            return heading;
        }

        CatalogEntry entry = catalog.get(token);
        var live = binding == null || PIN_TOKEN.equals(token) ? null
                : binding.findAccessPoint(controller, context, token);
        TextView name = new TextView(context);
        name.setText(live != null ? live.label : label(entry, token));
        name.setTextSize(16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(2), dp(8), dp(2));
        ImageView icon = new ImageView(context);
        Drawable drawable = live != null && live.drawable != null ? live.drawable : icon(entry);
        icon.setImageDrawable(drawable);
        icon.setColorFilter(name.getCurrentTextColor());
        icon.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.addView(icon, dp(48), dp(48));
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        boolean selected = position <= order.size();
        if (selected) {
            TextView handle = control("≡", "Drag to reorder " + name.getText());
            handle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    dragging = token;
                    if (!row.startDragAndDrop(null, new View.DragShadowBuilder(row), this, 0)) {
                        dragging = null;
                    }
                }
                return true;
            });
            row.addView(handle, dp(48), dp(48));
        }
        TextView action = control(selected ? "−" : "+", (selected ? "Remove " : "Add ") + name.getText());
        action.setEnabled(selected || !full);
        action.setAlpha(action.isEnabled() ? 1f : .35f);
        action.setOnClickListener(v -> {
            if (selected) order.remove(token);
            else if (order.size() < MAX_SELECTED_TOKENS && !order.contains(token)) order.add(token);
            rebuild();
        });
        row.addView(action, dp(48), dp(48));
        return row;
    }

    private TextView control(String symbol, String description) {
        TextView view = new TextView(context);
        view.setText(symbol);
        view.setTextSize(24);
        view.setGravity(Gravity.CENTER);
        view.setContentDescription(description);
        view.setBackgroundResource(android.R.drawable.list_selector_background);
        return view;
    }

    private String label(CatalogEntry entry, String token) {
        if (entry != null && !entry.label.equals(token)) return entry.label;
        if (entry != null && entry.labelResId != 0) {
            try {
                return context.getString(entry.labelResId);
            } catch (Resources.NotFoundException ignored) { }
        }
        return token.replace('_', ' ');
    }

    private Drawable icon(CatalogEntry entry) {
        if (entry != null && PIN_TOKEN.equals(entry.token)) return new ToolbarGlyph(true, true);
        if (entry != null) {
            Resources res = context.getResources();
            int id = entry.iconResId;
            if (!entry.iconResName.isEmpty()) {
                String actual = "";
                try {
                    actual = res.getResourceEntryName(id);
                } catch (Resources.NotFoundException ignored) { }
                if (!entry.iconResName.equals(actual)) {
                    id = res.getIdentifier(entry.iconResName, "drawable", context.getPackageName());
                    if (id == 0) {
                        // Manifest rename can leave the ARSC package name unchanged.
                        id = res.getIdentifier(entry.iconResName, "drawable", "com.google.android.inputmethod.latin");
                    }
                }
            }
            try {
                if (id != 0) return context.getDrawable(id);
            } catch (RuntimeException ignored) { }
        }
        return context.getDrawable(android.R.drawable.ic_menu_more);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
