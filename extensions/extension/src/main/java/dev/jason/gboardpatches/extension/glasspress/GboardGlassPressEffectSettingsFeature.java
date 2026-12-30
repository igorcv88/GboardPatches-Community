package dev.jason.gboardpatches.extension.glasspress;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Native Community settings page for Glass Press Effect (independent of theme and Frosted Glass). */
public final class GboardGlassPressEffectSettingsFeature implements GboardPatchesSettingsContract.Feature {
    @Override
    public String getEntryTitle() {
        return "Glass Press Effect";
    }

    @Override
    public String getEntrySummary() {
        return "Brilho suave e leve afundamento das teclas ao toque (independente de tema e Frosted Glass).";
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean enabled = prefs.getBoolean(PressEffect.PREF_ENABLED, false);
        GboardPatchesSettingsContract.ToggleRow toggle = new GboardPatchesSettingsContract.ToggleRow(
                "Ativar efeito de pressão no vidro",
                "Animação sob demanda durante o toque (~450 ms); zero custo de renderização em repouso. Funciona sobre tema nativo, importado, Theme Builder e Frosted Glass.",
                true,
                enabled,
                value -> {
                    if (!prefs.edit().putBoolean(PressEffect.PREF_ENABLED, value).commit()) {
                        throw new IllegalStateException("Unable to save Glass Press Effect setting");
                    }
                });
        GboardPatchesSettingsContract.Section section = new GboardPatchesSettingsContract.Section(
                "Feedback visual ao toque",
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
