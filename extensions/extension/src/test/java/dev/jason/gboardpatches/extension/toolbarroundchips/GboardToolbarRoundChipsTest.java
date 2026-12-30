package dev.jason.gboardpatches.extension.toolbarroundchips;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class GboardToolbarRoundChipsTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        GboardPatchesSettings.preferences(context).edit().clear().commit();
    }

    @Test
    public void disabledByDefaultAndAllSixStylesPersist() {
        assertFalse(GboardToolbarRoundChipsSettings.readEnabled(context));
        assertFalse(GboardToolbarRoundChipsSettings.readMenuGridEnabled(context));
        assertFalse(GboardToolbarRoundChipsSettings.readSmoothSuggestionsEnabled(context));

        GboardToolbarRoundChipsSettings.writeEnabled(context, true);
        GboardToolbarRoundChipsSettings.writeMenuGridEnabled(context, true);
        GboardToolbarRoundChipsSettings.writeSmoothSuggestionsEnabled(context, true);
        assertTrue(GboardToolbarRoundChipsSettings.readEnabled(context));
        assertTrue(GboardToolbarRoundChipsSettings.readMenuGridEnabled(context));
        assertTrue(GboardToolbarRoundChipsSettings.readSmoothSuggestionsEnabled(context));

        for (int style = 0; style <= 5; style++) {
            GboardToolbarRoundChipsSettings.writeSmoothSuggestionsStyle(context, style);
            assertEquals(style, GboardToolbarRoundChipsSettings.readSmoothSuggestionsStyle(context));
        }

        assertEquals(GboardToolbarRoundChipsSettings.DEFAULT_SMOOTH_SUGGESTIONS_DURATION_MS,
                GboardToolbarRoundChipsSettings.readSmoothSuggestionsDurationMs(context));
        GboardToolbarRoundChipsSettings.writeSmoothSuggestionsDurationMs(context, 420);
        assertEquals(420, GboardToolbarRoundChipsSettings.readSmoothSuggestionsDurationMs(context));
        GboardToolbarRoundChipsSettings.writeSmoothSuggestionsDurationMs(context, 50);
        assertEquals(GboardToolbarRoundChipsSettings.MIN_SMOOTH_SUGGESTIONS_DURATION_MS,
                GboardToolbarRoundChipsSettings.readSmoothSuggestionsDurationMs(context));
    }
}
