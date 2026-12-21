package dev.jason.gboardpatches.extension.iosstyle;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyle;
import dev.jason.gboardpatches.extension.keyboardstyle.KeyboardStyleSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class IosStyleRuntimeTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void inactiveByDefaultAndExclusiveWithOtherStyles() {
        assertFalse(IosStyleRuntime.isActive(context));
        View key = new View(context);
        IosStyleRuntime.afterSoftKeyBound(key, null);
        assertNull(key.getBackground());

        IosStyleRuntime.setEnabled(context, true);
        assertTrue(IosStyleRuntime.isActive(context));
        assertEquals(KeyboardStyle.IOS_STYLE, KeyboardStyleSettings.explicit(prefs));

        IosStyleRuntime.afterSoftKeyBound(key, null);
        assertNotNull(key.getBackground());

        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.FROSTED_GLASS);
        assertFalse(IosStyleRuntime.isActive(context));
        IosStyleRuntime.afterSoftKeyBound(key, null);
        assertNull(key.getBackground());
        assertEquals(1f, key.getScaleY(), 0.01f);
    }

    @Test
    public void preservesAsymmetricEdgeKeyPaddingForAAndL() {
        IosStyleRuntime.setEnabled(context, true);
        View keyA = new View(context);
        keyA.setPadding(24, 4, 6, 4);
        IosStyleRuntime.afterSoftKeyBound(keyA, null);
        assertNotNull(keyA.getBackground());
        android.graphics.Rect pad = new android.graphics.Rect();
        assertTrue(keyA.getBackground().getPadding(pad));
        assertTrue(pad.left >= 24);
        assertTrue(pad.left > pad.right);
    }

    @Test
    public void stylesInnerKeytopHostForAsymmetricAAndLWithoutPaintingOuterHitbox() {
        IosStyleRuntime.setEnabled(context, true);
        android.widget.FrameLayout softKeyA = new android.widget.FrameLayout(context);
        android.widget.LinearLayout wrapper = new android.widget.LinearLayout(context);
        android.widget.FrameLayout innerHost = new android.widget.FrameLayout(context);
        innerHost.setTag(".keytop.with-popup");
        wrapper.addView(innerHost);
        softKeyA.addView(wrapper);

        IosStyleRuntime.afterSoftKeyBound(softKeyA, null);
        // Outer 150-weight SoftKeyView must stay unpainted; inner 100-weight keytop gets the face.
        assertNull(softKeyA.getBackground());
        assertNotNull(innerHost.getBackground());

        // Switching away restores the inner keytop cleanly.
        KeyboardStyleSettings.write(prefs.edit(), KeyboardStyle.NATIVE);
        IosStyleRuntime.afterSoftKeyBound(softKeyA, null);
        assertNull(innerHost.getBackground());
    }

    @Test
    public void bodyHeightScaleClampsToSafeBounds() {
        IosStyleRuntime.writeBodyHeightScalePct(context, 50);
        assertEquals(IosStyleRuntime.MIN_BODY_HEIGHT_SCALE_PCT,
                IosStyleRuntime.readBodyHeightScalePct(context));
        IosStyleRuntime.writeBodyHeightScalePct(context, 200);
        assertEquals(IosStyleRuntime.MAX_BODY_HEIGHT_SCALE_PCT,
                IosStyleRuntime.readBodyHeightScalePct(context));
    }
}
