package dev.jason.gboardpatches.extension.frostedglass;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class FrostedGlassSheetDrawableTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void cachesShadersAndGeometryAcrossRepeatedDraws() {
        FrostedGlassSheetDrawable sheet = new FrostedGlassSheetDrawable();
        sheet.configure(3.0f, new float[]{24f, 24f, 0f, 0f}, true, 35, 40);
        sheet.setBounds(0, 0, 1080, 720);

        Bitmap bmp = Bitmap.createBitmap(1080, 720, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        sheet.draw(canvas);
        assertEquals(1, sheet.rebuildCountForTesting());

        // Repeated draw with identical bounds/config must reuse cached shaders (zero rebuild).
        sheet.draw(canvas);
        assertEquals(1, sheet.rebuildCountForTesting());

        // Changing specular intensity invalidates cache and rebuilds once.
        sheet.configure(3.0f, new float[]{24f, 24f, 0f, 0f}, true, 55, 40);
        sheet.draw(canvas);
        assertEquals(2, sheet.rebuildCountForTesting());
    }

    @Test
    public void usableDefaultsArePersistedAndSanitized() {
        assertEquals(28, GboardFrostedGlassSettings.readBlurStrength(prefs));
        assertEquals(35, GboardFrostedGlassSettings.readSpecularIntensity(prefs));
        assertEquals(40, GboardFrostedGlassSettings.readEdgeSpread(prefs));
        assertEquals(8, GboardFrostedGlassSettings.readEngraveWidthTenthsDp(prefs));

        GboardFrostedGlassSettings.writeSpecularIntensity(context, 150);
        assertEquals(100, GboardFrostedGlassSettings.readSpecularIntensity(prefs));

        GboardFrostedGlassSettings.writeEngraveWidthTenthsDp(context, -5);
        assertEquals(0, GboardFrostedGlassSettings.readEngraveWidthTenthsDp(prefs));
    }
}
