package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import dev.jason.gboardpatches.extension.R;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardSettingsText;

public final class GboardEditingAccessPointsSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String PREVIEW_IMAGE_ENABLED =
            "settings-previews/editingaccesspoints/01_toolbar_editing_buttons.png";
    private final Context context;

    public GboardEditingAccessPointsSettingsFeature(Context context) { this.context = context; }

    @Override public String getEntryTitle() { return text(R.string.gboard_edit_ap_title); }
    @Override public String getEntrySummary() { return text(R.string.gboard_edit_ap_summary); }
    @Override public boolean isAvailable(Context host) {
        return GboardPatchesFeatureAvailability.hasFeature(host,
                GboardPatchesFeatureAvailability.FEATURE_EDITING_ACCESS_POINTS);
    }

    @Override public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            return buildSettingsScreen(host);
        } catch (Throwable ignored) {
            return new GboardPatchesSettingsContract.Screen(
                    getEntryTitle(), text(R.string.gboard_patches_header_badge), getEntryTitle(),
                    "", List.of(new GboardPatchesSettingsContract.StatusBlock(
                            getEntryTitle(), text(R.string.gboard_edit_ap_error),
                            GboardPatchesSettingsContract.StatusTone.WARNING)), List.of());
        }
    }

    private GboardPatchesSettingsContract.Screen buildSettingsScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context owner = host.getContext();
        SharedPreferences preferences = GboardPatchesSettings.preferences(owner);
        boolean enabled = GboardEditingAccessPointsSettings.read(preferences,
                GboardEditingAccessPointsSettings.ENABLED);
        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                getEntryTitle(), text(R.string.gboard_edit_ap_restart), true, enabled,
                value -> write(owner, GboardEditingAccessPointsSettings.ENABLED, value),
                new GboardPatchesSettingsContract.PreviewSpec(
                        getEntryTitle(),
                        "",
                        new GboardPatchesSettingsContract.PreviewImage(
                                PREVIEW_IMAGE_ENABLED, ""))));
        for (EditorAction action : EditorAction.values()) {
            String key = GboardEditingAccessPointsSettings.key(action);
            rows.add(new GboardPatchesSettingsContract.ToggleRow(
                    text(label(action)), "", enabled,
                    GboardEditingAccessPointsSettings.read(preferences, key),
                    value -> write(owner, key, value)));
        }
        List<GboardPatchesSettingsContract.Row> suggestions = new ArrayList<>();
        suggestions.add(new GboardPatchesSettingsContract.ToggleRow("Learn typed words",
                "Learns a word after two explicit taps on its original spelling.", true,
                preferences.getBoolean(dev.jason.gboardpatches.extension.learnwords.LearnWordsRuntime.PREF_ENABLED, true),
                value -> write(owner, dev.jason.gboardpatches.extension.learnwords.LearnWordsRuntime.PREF_ENABLED, value)));
        suggestions.add(new GboardPatchesSettingsContract.ToggleRow("At-mention suggestions",
                "Suggests learned @handles and domains in the suggestion strip.", true,
                dev.jason.gboardpatches.extension.atmention.AtMentionStore.isEnabled(owner),
                value -> {
                    if (!dev.jason.gboardpatches.extension.atmention.AtMentionStore.setEnabled(owner, value)) {
                        throw new IllegalStateException("Unable to save at-mention setting");
                    }
                }));
        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(), text(R.string.gboard_patches_header_badge), getEntryTitle(),
                getEntrySummary(), List.of(),
                List.of(new GboardPatchesSettingsContract.Section(
                        text(R.string.gboard_edit_ap_section_feature), rows),
                        new GboardPatchesSettingsContract.Section("Suggestions", suggestions)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    @SuppressLint("ApplySharedPref")
    private static void write(Context context, String key, boolean value) {
        if (!GboardPatchesSettings.preferences(context).edit().putBoolean(key, value).commit()) {
            throw new IllegalStateException("Unable to save editing buttons");
        }
    }

    private int label(EditorAction action) {
        return switch (action) {
            case SELECT_ALL -> R.string.gboard_edit_ap_select_all;
            case COPY -> R.string.gboard_edit_ap_copy;
            case CUT -> R.string.gboard_edit_ap_cut;
            case PASTE -> R.string.gboard_edit_ap_paste;
            case UNDO -> R.string.gboard_edit_ap_undo;
            case REDO -> R.string.gboard_edit_ap_redo;
        };
    }

    private String text(int id) { return GboardSettingsText.get(context, id); }
}
