package dev.jason.gboardpatches.extension.clipboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.jason.gboardpatches.extension.clipboard.header.GboardClipboardHeaderActions;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The select-all and search controls share one skin and one slot geometry in the native row. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class GboardClipboardControlSkinTest {
    private static final int PEER = 72, GAP = 12, HEADER_WIDTH = 900;
    private final Object keyboard = new Object();
    private Activity activity;
    private LinearLayout header, icons;
    private TextView title;
    private ImageView nativeA, nativeB;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        header = new LinearLayout(activity);
        title = new TextView(activity);
        title.setText("Clipboard");
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, PEER, 1f));
        icons = new LinearLayout(activity);
        header.addView(icons, new LinearLayout.LayoutParams(-2, PEER));
        nativeA = nativeControl(Color.CYAN);
        nativeB = nativeControl(Color.CYAN);
        icons.addView(nativeA, params(GAP));
        icons.addView(nativeB, params(0));
        activity.setContentView(header);
        layoutHeader();
    }

    @After public void tearDown() {
        GboardClipboardHeaderActions.close(keyboard);
        activity.finish();
    }

    private ImageView nativeControl(int tint) {
        ImageView view = new ImageView(activity);
        view.setImageTintList(ColorStateList.valueOf(tint));
        return view;
    }

    private static LinearLayout.LayoutParams params(int rightMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(PEER, PEER);
        params.rightMargin = rightMargin;
        return params;
    }

    private void layoutHeader() {
        header.measure(View.MeasureSpec.makeMeasureSpec(HEADER_WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(PEER, View.MeasureSpec.EXACTLY));
        header.layout(0, 0, HEADER_WIDTH, PEER);
    }

    /** Select-all, as the header session creates and skins it. */
    private ImageButton attachSelectAll() {
        GboardClipboardHeaderActions.stateChanged(keyboard, true);
        FakeAction action = new FakeAction();
        GboardClipboardHeaderActions.attach(keyboard, header, icons, nativeA, title,
                new View(activity), action, action);
        ImageButton button = (ImageButton) icons.getChildAt(0);
        settle(null);
        return button;
    }

    /** The row's layout passes alternate with the skin until the slot sizes stop changing. */
    private void settle(ClipboardSearchUiAdapter search) {
        for (int pass = 0; pass < 4; pass++) {
            layoutHeader();
            GboardClipboardHeaderActions.update(keyboard);
            if (search != null) search.alignToPeers();
        }
        layoutHeader();
        if (search != null) search.alignToPeers();
    }

    @Test public void selectAllTakesTheNativePeerSlotAndGlyphTint() {
        ImageButton button = attachSelectAll();
        LinearLayout.LayoutParams slot = (LinearLayout.LayoutParams) button.getLayoutParams();
        assertEquals(PEER, slot.width);
        assertEquals(PEER, slot.height);
        assertEquals("trailing gap copied from the native controls", GAP, slot.rightMargin);
        assertTrue(button.getDrawable() instanceof ClipboardControlSkin.Glyph);
        assertEquals(Color.CYAN, ((ClipboardControlSkin.Glyph) button.getDrawable()).foreground());
    }

    @Test public void selectAllUsesTheSharedDiscAndPressOverlayNotItsOwnRipple() {
        ImageButton button = attachSelectAll();
        assertTrue(button.getBackground() instanceof InsetDrawable);
        assertTrue(button.getForeground() instanceof InsetDrawable);
        assertFalse(containsRipple(button.getBackground()));
        assertFalse(containsRipple(button.getForeground()));
        assertNotNull(button.getForeground());
    }

    private static boolean containsRipple(android.graphics.drawable.Drawable drawable) {
        if (drawable instanceof RippleDrawable) return true;
        if (drawable instanceof android.graphics.drawable.DrawableWrapper wrapper) {
            return containsRipple(wrapper.getDrawable());
        }
        return false;
    }

    @Test public void selectAllReservesRealSpaceWithoutOverlappingTitleOrNativeControls() {
        ImageButton button = attachSelectAll();
        assertSame(button, icons.getChildAt(0));
        assertNoOverlap(icons);
        assertTrue("icons stay clear of the title", icons.getLeft() >= title.getRight());
        // Without a reserved slot the row would not have grown to hold the control.
        assertTrue(icons.getWidth() >= PEER * 3 + GAP * 2);
    }

    @Test public void searchAndSelectAllCoexistInOrderWithoutCopyingEachOther() {
        ClipboardSearchUiAdapter search = new ClipboardSearchUiAdapter(icons, () -> { });
        ImageButton selectAll = attachSelectAll();
        settle(search);
        assertSame("select all sits left of search", selectAll, icons.getChildAt(0));
        assertSame(search.search, icons.getChildAt(1));
        assertSame(nativeA, icons.getChildAt(2));
        assertNoOverlap(icons);
        // Both are tinted by the native control, never by one another.
        assertEquals(Color.CYAN, search.iconColor());
        assertEquals(Color.CYAN, ((ClipboardControlSkin.Glyph) selectAll.getDrawable()).foreground());
        assertEquals(search.search.getWidth(), selectAll.getWidth());
        assertEquals(search.search.getHeight(), selectAll.getHeight());
        search.close();
    }

    @Test public void creationOrderDoesNotChangeTheRowOrder() {
        ImageButton selectAll = attachSelectAll();
        ClipboardSearchUiAdapter search = new ClipboardSearchUiAdapter(icons, () -> { });
        settle(search);
        assertSame(selectAll, icons.getChildAt(0));
        assertSame(search.search, icons.getChildAt(1));
        assertNoOverlap(icons);
        search.close();
    }

    @Test public void injectedControlsAreNeverUsedAsPeerOrTemplate() {
        ImageButton selectAll = attachSelectAll();
        ClipboardSearchUiAdapter search = new ClipboardSearchUiAdapter(icons, () -> { });
        settle(search);
        assertTrue(ClipboardControlSkin.owns(selectAll));
        assertTrue(ClipboardControlSkin.owns(search.search));
        assertFalse(ClipboardControlSkin.owns(nativeA));
        // Make the injected controls the left-most, widest views: a native peer must still win.
        ClipboardControlSkin skin = new ClipboardControlSkin(new ImageButton(activity), icons);
        ClipboardControlSkin.Peer peer = skin.measure();
        assertSame(nativeA, peer.view);
        skin.release();
        search.close();
    }

    @Test public void closingReleasesOwnershipAndRemovesTheControls() {
        ImageButton selectAll = attachSelectAll();
        ClipboardSearchUiAdapter search = new ClipboardSearchUiAdapter(icons, () -> { });
        search.close();
        assertFalse(ClipboardControlSkin.owns(search.search));
        assertEquals(-1, icons.indexOfChild(search.search));
        GboardClipboardHeaderActions.close(keyboard);
        assertFalse(ClipboardControlSkin.owns(selectAll));
        assertEquals(-1, icons.indexOfChild(selectAll));
        assertEquals(2, icons.getChildCount());
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void glyphIsSizedLikeTheRenderedNativeGlyph() {
        android.graphics.drawable.ShapeDrawable glyph = new android.graphics.drawable.ShapeDrawable();
        glyph.setIntrinsicWidth(30);
        glyph.setIntrinsicHeight(30);
        glyph.getPaint().setColor(Color.BLACK);
        nativeA.setImageDrawable(glyph);
        nativeA.setImageTintList(null);
        nativeA.setColorFilter(0xffe8eaed);
        nativeA.setScaleType(ImageView.ScaleType.CENTER);
        ImageButton button = attachSelectAll();
        assertEquals(30, button.getDrawable().getIntrinsicWidth());
        assertEquals(0xffe8eaed, ((ClipboardControlSkin.Glyph) button.getDrawable()).foreground());
    }

    private static void assertNoOverlap(LinearLayout row) {
        int previousEnd = Integer.MIN_VALUE;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() == View.GONE) continue;
            assertTrue("child " + i + " starts at " + child.getLeft() + " before " + previousEnd,
                    child.getLeft() >= previousEnd);
            previousEnd = child.getRight();
        }
    }

    private static final class FakeAction implements GboardClipboardHeaderActions.Access,
            GboardClipboardHeaderActions.Selection {
        @Override public boolean isCurrent(Object owner, View header) { return true; }
        @Override public GboardClipboardHeaderActions.Settings settings(Context context) {
            return new GboardClipboardHeaderActions.Settings("Select all", "No clips", false);
        }
        @Override public void report(Throwable failure) { throw new AssertionError(failure); }
        @Override public boolean hasSelectableItems(Object owner, boolean excludePinned) { return true; }
        @Override public void selectAll(Object owner, boolean excludePinned) { }
    }
}
