package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Native Community settings page for Backspace Repeat Haptics. */
public final class GboardBackspaceRepeatHapticsSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    @Override
    public String getEntryTitle() {
        return "Backspace Repeat Haptics";
    }

    @Override
    public String getEntrySummary() {
        return "Um pulso tátil a cada repetição nativa ao segurar Backspace.";
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean enabled = prefs.getBoolean(TypingAssist.PREF_BACKSPACE_HAPTIC, false);
        GboardPatchesSettingsContract.ToggleRow toggle = new GboardPatchesSettingsContract.ToggleRow(
                "Vibração na repetição do Backspace",
                "Emite feedback tátil sincronizado com cada exclusão repetida ao manter Backspace pressionado.",
                true,
                enabled,
                value -> {
                    if (!prefs.edit().putBoolean(TypingAssist.PREF_BACKSPACE_HAPTIC, value).commit()) {
                        throw new IllegalStateException("Unable to save backspace repeat haptics setting");
                    }
                });
        GboardPatchesSettingsContract.Section section = new GboardPatchesSettingsContract.Section(
                "Feedback tátil",
                null,
                GboardPatchesSettingsContract.SectionStyle.DEFAULT,
                Collections.singletonList(toggle));
        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                "Feedback",
                getEntryTitle(),
                getEntrySummary(),
                Collections.emptyList(),
                Collections.singletonList(section),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
