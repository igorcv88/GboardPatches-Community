package dev.jason.gboardpatches.extension.secondtoolbar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class GboardSecondToolbarSettingsTest {
    private SharedPreferences freshPreferences() {
        SharedPreferences preferences = RuntimeEnvironment.getApplication()
                .getSharedPreferences("second_toolbar_test", Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
        return preferences;
    }

    @Test public void unavailableSettingsCannotBeEnabledByRuntimeOverride() {
        assertFalse(GboardSecondToolbarSettings.readRuntime(null, true, true).enabled);
        assertTrue(GboardSecondToolbarSettings.readRuntime(null, true).selectedTokens.isEmpty());
    }

    @Test public void defaultsDoNotEnableRowOrOverwriteExistingSettings() {
        SharedPreferences prefs = freshPreferences();
        prefs.edit().putString(GboardSecondToolbarConfig.PREF_KEY_POSITION, "below").commit();
        GboardSecondToolbarSettings.ensureDefaults(prefs);
        GboardSecondToolbarSettings.Snapshot state = GboardSecondToolbarSettings.read(prefs);
        assertFalse(state.enabled);
        assertTrue(state.toolbarToggleEnabled);
        assertFalse(state.autoCloseAfterTap);
        assertFalse(state.positionAbove);
        assertEquals(GboardSecondToolbarConfig.defaultTokens(), state.selectedTokens);
    }

    @Test public void runtimeReadsPinOrderAndPortablePreferenceTypes() {
        SharedPreferences prefs = freshPreferences();
        prefs.edit()
                .putString(GboardSecondToolbarConfig.PREF_KEY_ENABLED, "true")
                .putString(GboardSecondToolbarConfig.PREF_KEY_VISIBLE_COUNT, "99")
                .putBoolean(GboardSecondToolbarConfig.PREF_KEY_AUTO_CLOSE_AFTER_TAP, true)
                .putString(GboardSecondToolbarConfig.PREF_KEY_TOKENS_JSON,
                        GboardSecondToolbarConfig.serializeTokensJson(
                                List.of("clipboard", "text_editing", "clipboard",
                                        GboardSecondToolbarConfig.PIN_TOKEN)))
                .commit();
        GboardSecondToolbarSettings.Snapshot state = GboardSecondToolbarSettings.readRuntime(prefs, null);
        assertTrue(state.enabled);
        assertTrue(state.autoCloseAfterTap);
        assertEquals(GboardSecondToolbarConfig.MAX_VISIBLE_COUNT, state.visibleCount);
        assertEquals(List.of("clipboard", "textediting", GboardSecondToolbarConfig.PIN_TOKEN),
                state.selectedTokens);
        assertFalse(GboardSecondToolbarSettings.readRuntime(prefs, null, false).autoCloseAfterTap);
        assertTrue(GboardSecondToolbarSettings.readRuntime(prefs, false).selectedTokens.isEmpty());
        assertTrue(GboardSecondToolbarSettings.readRuntime(prefs, false).autoCloseAfterTap);
    }

    @Test public void codecBoundsDeduplicatesAndPreservesOrder() {
        ArrayList<String> values = new ArrayList<>();
        values.add("text_editing");
        values.add("textediting");
        for (int i = 0; i < 100; i++) values.add("action_" + i);
        List<String> decoded = GboardSecondToolbarConfig.parseTokensJson(
                GboardSecondToolbarConfig.serializeTokensJson(values));
        assertEquals(GboardSecondToolbarConfig.MAX_SELECTED_TOKENS, decoded.size());
        assertEquals("textediting", decoded.get(0));
        assertEquals("action_0", decoded.get(1));
        assertEquals(GboardSecondToolbarConfig.defaultTokens(),
                GboardSecondToolbarConfig.parseTokensJson("invalid"));
        assertTrue(GboardSecondToolbarConfig.parseTokensJson("[]").isEmpty());
    }

    @Test public void catalogCodecRetainsResourceMetadata() {
        var first = new GboardSecondToolbarConfig.CatalogEntry(
                "clipboard", "Clipboard", 123, "ic_clip", 456);
        var duplicate = new GboardSecondToolbarConfig.CatalogEntry("clipboard", "Duplicate", 0, "");
        var decoded = GboardSecondToolbarConfig.parseCatalogJson(
                GboardSecondToolbarConfig.serializeCatalogJson(List.of(first, duplicate)));
        assertEquals(1, decoded.size());
        assertEquals("Clipboard", decoded.get(0).label);
        assertEquals(123, decoded.get(0).iconResId);
        assertEquals("ic_clip", decoded.get(0).iconResName);
        assertEquals(456, decoded.get(0).labelResId);
    }
}
