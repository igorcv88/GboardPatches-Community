package dev.jason.gboardpatches.extension.customholdpopups;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class GboardCustomHoldPopupsTest {
    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = GboardPatchesSettings.preferences(context);
        prefs.edit().clear().commit();
    }

    @Test
    public void disabledByDefaultAndCrudPersistsRules() {
        assertFalse(GboardCustomHoldPopupsSettings.readEnabled(prefs));
        GboardCustomHoldPopupsSettings.writeEnabled(prefs, true);
        assertTrue(GboardCustomHoldPopupsSettings.readEnabled(prefs));

        assertTrue(GboardCustomHoldPopupsSettings.addCustomSymbol(prefs, "a", "§"));
        List<GboardCustomHoldPopupsSettings.CustomEntry> entries =
                GboardCustomHoldPopupsSettings.listAllCustomEntries(prefs);
        assertEquals(1, entries.size());
        assertEquals("a", entries.get(0).baseKey);
        assertEquals("§", entries.get(0).replacementSymbol);

        GboardCustomHoldPopupsSettings.resetAllCustomBindings(prefs);
        assertTrue(GboardCustomHoldPopupsSettings.listAllCustomEntries(prefs).isEmpty());
    }
}
