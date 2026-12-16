package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class GboardEditingAccessPointsSettingsFeatureTest {
    private Context context;
    private SharedPreferences preferences;
    private GboardEditingAccessPointsSettingsFeature feature;
    private GboardPatchesSettingsContract.FeatureHost host;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        preferences = GboardPatchesSettings.preferences(context);
        preferences.edit().clear().putString("pref_settings_ui_language", "en").commit();
        context.getApplicationInfo().metaData = new Bundle();
        feature = new GboardEditingAccessPointsSettingsFeature(context);
        host = new GboardPatchesSettingsContract.FeatureHost() {
            public Context getContext() { return context; }
            public void submit(GboardPatchesSettingsContract.Intent intent) {}
        };
    }

    @Test public void visibilityRequiresItsOwnMarker() {
        assertFalse(feature.isAvailable(context));
        context.getApplicationInfo().metaData.putBoolean(
                GboardPatchesFeatureAvailability.FEATURE_FLOATING_WEB_SEARCH, true);
        assertFalse(feature.isAvailable(context));
        context.getApplicationInfo().metaData.putBoolean(
                GboardPatchesFeatureAvailability.FEATURE_EDITING_ACCESS_POINTS, true);
        assertTrue(feature.isAvailable(context));
    }

    @Test public void sevenSwitchesPersistAndPreviewIsAttachedToOverallSwitch() {
        GboardPatchesSettingsContract.Screen screen = feature.buildScreen(host);
        assertEquals("Feature", screen.getSections().get(0).getTitle());
        assertEquals("Add Select All, Copy, Cut, Paste, Undo and Redo to the menu. Local undo covers captured toolbar Paste/Cut and verified native clipboard text in eligible fields up to 32,768 UTF-16 units. One verified external plain-text paste can be recovered in a complete field up to 262,144 UTF-16 units.", screen.getHeaderSummary());
        assertEquals(15, screen.getRows().size());
        GboardPatchesSettingsContract.ToggleRow overall =
                (GboardPatchesSettingsContract.ToggleRow) screen.getRows().get(0);
        assertTrue(overall.isChecked());
        assertEquals("Changes take effect after you force stop and restart Gboard.",
                overall.getSummary());
        GboardPatchesSettingsContract.PreviewImage image =
                (GboardPatchesSettingsContract.PreviewImage) overall.getPreviewSpec()
                        .getMediaItems().get(0);
        assertEquals("settings-previews/editingaccesspoints/01_toolbar_editing_buttons.png",
                image.getAssetPath());
        overall.getToggleAction().accept(false);
        assertFalse(GboardEditingAccessPointsRuntime.enabled(context, EditorAction.PASTE));
        assertFalse(feature.buildScreen(host).getRows().get(1).isEnabled());
        overall.getToggleAction().accept(true);
        GboardPatchesSettingsContract.ToggleRow copy =
                (GboardPatchesSettingsContract.ToggleRow) feature.buildScreen(host).getRows().get(2);
        copy.getToggleAction().accept(false);
        assertFalse(GboardEditingAccessPointsRuntime.enabled(context, EditorAction.COPY));
        assertTrue(GboardEditingAccessPointsRuntime.enabled(context, EditorAction.CUT));
    }

    @Test public void traditionalChineseCopyAndRenderFailureAreSafe() {
        preferences.edit().putString("pref_settings_ui_language", "zh-Hant").commit();
        GboardPatchesSettingsContract.Screen screen = feature.buildScreen(host);
        assertEquals("功能", screen.getSections().get(0).getTitle());
        assertEquals("將全選、複製、剪下、貼上、復原與重做加入選單。本機復原支援已擷取的工具列貼上／剪下與已驗證的原生剪貼簿文字，限可讀取且不超過 32,768 個 UTF-16 單位的文字欄位；完整可讀且不超過 262,144 個 UTF-16 單位的欄位可復原一次經驗證的外部純文字貼上。", screen.getHeaderSummary());
        assertEquals("強制停止並重新啟動 Gboard 後生效", screen.getRows().get(0).getSummary());
        assertEquals(1, feature.buildScreen(null).getStatusBlocks().size());
    }
}
