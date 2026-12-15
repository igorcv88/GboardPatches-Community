package dev.jason.gboardpatches.extension.secondtoolbar;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarRuntime.*;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarConfig.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class ToolbarControlsTest {
    private Context context;
    private FrameLayout root, header;
    private LinearLayout row;
    private ToolbarState state;

    private void bind(String name, Object value) throws Exception {
        var field = GboardSecondToolbarRuntime.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(null, value);
    }

    @Before public void prepare() throws Exception {
        resetForTests();
        context = RuntimeEnvironment.getApplication();
        root = new FrameLayout(context);
        header = new FrameLayout(context);
        root.addView(header);
        header.layout(0, 0, 1080, 84);
        row = new LinearLayout(context);
        root.addView(row);
        ImageView fixed = ToolbarAnchor.control(row, false, 30, Color.BLACK);
        fixed.setTag(ToolbarAnchor.FIXED);
        row.addView(fixed, 44, 80);
        state = new ToolbarState(true, true, true, List.of(createPinButton(context)));
        bind("activeState", state);
        bind("activeBar", new WeakReference<>(row));
        bind("activeHeaderHolder", new WeakReference<>(header));
    }

    @After public void clear() { resetForTests(); }

    private ImageView menu() {
        ImageView icon = new ImageView(context);
        icon.setTag(".access-point-menu-icon.test");
        icon.setImageDrawable(new ColorDrawable(Color.BLUE));
        icon.setAlpha(.75f);
        header.addView(icon);
        icon.layout(30, 18, 78, 66);
        return icon;
    }

    @Test public void collapseAndRestoreAcrossContextRebuild() {
        header.addView(new View(context));
        ImageView original = menu();
        assertSame(original, ToolbarAnchor.find(header));
        setCollapsed(true);
        setCollapsed(true);
        assertEquals(View.GONE, row.getVisibility());
        assertEquals(108, row.getChildAt(0).getLayoutParams().width);
        assertEquals(3, root.getChildCount());
        assertEquals(0f, original.getAlpha(), .001f);
        header.removeView(original);
        ImageView replacement = menu();
        var drawable = replacement.getDrawable();
        replacement.setOnClickListener(v -> v.setSelected(true));
        int accessibility = replacement.getImportantForAccessibility();
        syncControls();
        syncControls();
        assertEquals(.75f, original.getAlpha(), .001f);
        assertEquals(0f, replacement.getAlpha(), .001f);
        assertEquals(3, root.getChildCount());
        root.getChildAt(2).performClick();
        setCollapsed(false);
        assertEquals(View.VISIBLE, row.getVisibility());
        assertEquals(2, root.getChildCount());
        assertEquals(.75f, replacement.getAlpha(), .001f);
        assertSame(drawable, replacement.getDrawable());
        assertEquals(accessibility, replacement.getImportantForAccessibility());
        assertTrue(replacement.performClick());
        assertTrue(replacement.isSelected());
        assertTrue(state.enabled);
        setCollapsed(true);
        resetForTests();
        assertEquals(.75f, replacement.getAlpha(), .001f);
    }

    static final class HeaderKey extends FrameLayout {
        int c = -40005;
        HeaderKey(Context context) {
            super(context);
            setId(0x7f0b04f8);
        }
        public Object h() { return this; }
    }

    @Test public void contextualForegroundStaysHiddenWithInvisibleContent() {
        HeaderKey key = new HeaderKey(context);
        header.addView(key);
        key.layout(0, 0, 96, 84);
        View content = new View(context);
        key.addView(content);
        content.setVisibility(View.INVISIBLE);
        assertSame(key, ToolbarAnchor.find(header));
        setCollapsed(true);
        key.c = -40006;
        ColorDrawable foreground = new ColorDrawable(Color.WHITE);
        key.setForeground(foreground);
        syncControls();
        assertEquals(0f, key.getAlpha(), .001f);
        setCollapsed(false);
        assertSame(foreground, key.getForeground());
        assertEquals(1f, key.getAlpha(), .001f);
        key.c = 42;
        assertNull(ToolbarAnchor.find(header));
    }

    @Test public void successfulActionRespectsPinAndNeverWritesGlobalSwitch() throws Exception {
        menu();
        var service = new android.inputmethodservice.InputMethodService();
        bind("activeService", new WeakReference<>(service));
        ToolbarHost host = new ToolbarHost() {
            public ToolbarState loadState(Context c) { return state; }
            public boolean triggerButton(android.inputmethodservice.InputMethodService ime, String token) {
                return true;
            }
            public void setEnabled(Context c, boolean enabled) { fail("Global switch changed"); }
        };
        bind("activeState", state.withAutoCloseAfterTap(false));
        collapseAfterTap(service, host);
        assertEquals(View.VISIBLE, row.getVisibility());
        bind("activeState", state.withAutoCloseAfterTap(true));
        collapseAfterTap(service, host);
        assertEquals(View.GONE, row.getVisibility());
    }

    @Test public void fixedControlNeverConsumesAToken() {
        assertEquals(List.of(PIN_TOKEN), parseTokensJson("[\"second_toolbar_toggle\",\"second_toolbar_pin\"]"));
        assertTrue(parseCatalogJson("[{\"token\":\"second_toolbar_toggle\"}]").isEmpty());
        assertFalse(defaultTokens().contains(TOOLBAR_TOGGLE_TOKEN));
        assertTrue(state.withAutoCloseAfterTap(true).closesAfterTap());
        assertFalse(state.withAutoCloseAfterTap(false).closesAfterTap());
    }

    @Test public void collapseControlSharesTheHeaderAreaFillAndThemeSurfaceToken() {
        View area = new View(context);
        area.setTag(".keyboard-header-area");
        area.setBackground(new ColorDrawable(0x1affffff));
        header.addView(area);
        row.setBackground(new ColorDrawable(0xcc808080)); // holder fill stays under the whole row
        LinearLayout buttons = new LinearLayout(context);
        buttons.setTag(SURFACE_TAG);
        row.addView(buttons);
        syncHeaderBackground(row, header);
        View fixed = row.findViewWithTag(ToolbarAnchor.FIXED);
        assertTrue("panel opacity treats the control as a header-area surface",
                ((String) fixed.getTag()).contains(".keyboard-header-area"));
        assertTrue(fixed.getBackground() instanceof ColorDrawable);
        assertTrue(buttons.getBackground() instanceof ColorDrawable);
        assertNotSame(buttons.getBackground(), fixed.getBackground());
        assertEquals(((ColorDrawable) buttons.getBackground()).getColor(),
                ((ColorDrawable) fixed.getBackground()).getColor());
        assertEquals(0x1affffff, ((ColorDrawable) fixed.getBackground()).getColor());
    }

    @Test public void reservedWidthAppliedBeforeSizing() {
        menu();
        LinearLayout buttons = new LinearLayout(context);
        buttons.setTag(BUTTONS_CONTAINER_TAG);
        row.addView(buttons);
        buttons.addView(new View(context), 20, 40);
        syncControls();
        for (int size : new int[]{18, 44, 72}) {
            for (int count : new int[]{3, 7, 10}) {
                syncHeaderAlignment(row, header, size, ALIGNMENT_LEFT, count);
                assertEquals(resolveIndependentSlotWidthPx(context, 1080 - 108, size, count),
                        buttons.getChildAt(0).getLayoutParams().width);
            }
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void pinCenterAlphaSurvivesTint() {
        for (boolean pinned : new boolean[]{false, true}) {
            Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            ToolbarGlyph glyph = new ToolbarGlyph(true, pinned);
            glyph.setBounds(0, 0, 96, 96);
            glyph.setColorFilter(Color.RED, PorterDuff.Mode.SRC_IN);
            glyph.draw(new Canvas(bitmap));
            assertEquals(pinned ? Color.RED : Color.TRANSPARENT, bitmap.getPixel(48, 48));
        }
    }
}
