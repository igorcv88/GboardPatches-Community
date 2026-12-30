package dev.jason.gboardpatches.extension.toolbarroundchips;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for Toolbar Round Chips (C8 / ID 119). */
public final class GboardToolbarRoundChipsSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Chips arredondados na barra";
    private static final String SUMMARY = "Fundo circular adaptativo nos ícones da barra de ferramentas e no botão de menu";

    public GboardToolbarRoundChipsSettingsFeature(Context ignored) {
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
                context, GboardPatchesFeatureAvailability.FEATURE_TOOLBAR_ROUND_CHIPS);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        boolean chipsEnabled = GboardToolbarRoundChipsSettings.readEnabled(context);
        boolean menuGridEnabled = GboardToolbarRoundChipsSettings.readMenuGridEnabled(context);

        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Chips arredondados na barra",
                "Adiciona fundo circular adaptativo aos ícones da barra superior.",
                true,
                chipsEnabled,
                next -> {
                    GboardToolbarRoundChipsSettings.writeEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Chip no botão de menu (⊞)",
                "Aplica fundo circular destacado ao botão de grade de menus.",
                true,
                menuGridEnabled,
                next -> {
                    GboardToolbarRoundChipsSettings.writeMenuGridEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Barra de ferramentas", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
