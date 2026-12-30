package dev.jason.gboardpatches.extension.toolbarroundchips;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for Smooth Suggestion Animations (C7 / ID 101). */
public final class GboardSmoothSuggestionsSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Animações suaves nas sugestões";
    private static final String SUMMARY = "6 estilos de transição para as sugestões da barra superior";

    public GboardSmoothSuggestionsSettingsFeature(Context ignored) {
    }

    @Override
    public String getEntryTitle() {
        return TITLE;
    }

    @Override
    public String getEntrySummary() {
        return SUMMARY;
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_SMOOTH_SUGGESTIONS);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        boolean enabled = GboardToolbarRoundChipsSettings.readSmoothSuggestionsEnabled(context);

        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Ativar animações nas sugestões",
                "Anima suavemente os chips de sugestão ao aparecerem ou atualizarem.",
                true,
                enabled,
                next -> {
                    GboardToolbarRoundChipsSettings.writeSmoothSuggestionsEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        if (enabled) {
            int durationMs = GboardToolbarRoundChipsSettings.readSmoothSuggestionsDurationMs(context);
            String[] durLabels = {"Rápida (180 ms)", "Ágil (240 ms)", "Padrão (300 ms)", "Suave (420 ms)", "Lenta (550 ms)"};
            String[] durValues = {"180", "240", "300", "420", "550"};
            rows.add(new GboardPatchesSettingsContract.SelectorRow(
                    "Duração real da animação",
                    "Independente da escala de animação do sistema (ex.: 0,33×).",
                    durationMs + " ms",
                    true,
                    () -> GboardPatchesSettingsContract.showChoiceDialog(
                            host, "Duração real da animação", durLabels, durValues, String.valueOf(durationMs),
                            null, null, val -> {
                                try {
                                    GboardToolbarRoundChipsSettings.writeSmoothSuggestionsDurationMs(
                                            context, Integer.parseInt(val));
                                } catch (NumberFormatException ignored) {
                                }
                                GboardPatchesSettingsContract.refresh(host);
                            })));
            rows.add(new GboardPatchesSettingsContract.CustomViewRow(
                    ctx -> GboardSmoothSuggestionsStudioView.create(host)));
        }
        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Animação das sugestões", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
