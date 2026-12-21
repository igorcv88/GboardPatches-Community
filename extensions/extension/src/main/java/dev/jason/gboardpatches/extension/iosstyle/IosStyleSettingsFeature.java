package dev.jason.gboardpatches.extension.iosstyle;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for iOS Keyboard Style (C9 / ID 132). */
public final class IosStyleSettingsFeature implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Estilo iOS";
    private static final String SUMMARY = "Proporções, cantos, sombra inferior e feedback de toque no estilo iOS";

    public IosStyleSettingsFeature(Context ignored) {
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
                context, GboardPatchesFeatureAvailability.FEATURE_IOS_STYLE);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        boolean active = IosStyleRuntime.isActive(context);
        int heightPct = IosStyleRuntime.readBodyHeightScalePct(context);

        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Ativar estilo iOS",
                "Seleciona o estilo iOS no seletor de estilo do teclado (preserva autocorreção espacial, Flick Case e gestos).",
                true,
                active,
                next -> {
                    IosStyleRuntime.setEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        String[] labels = {"Compacto (92%)", "Padrão iOS (100%)", "Alto (108%)", "Extra alto (114%)"};
        String[] values = {"92", "100", "108", "114"};
        rows.add(new GboardPatchesSettingsContract.SelectorRow(
                "Proporção de altura do corpo alfabético",
                "Ajusta proporcionalmente a altura das teclas mantendo o redimensionamento manual do Gboard.",
                heightPct + "%",
                active,
                () -> GboardPatchesSettingsContract.showChoiceDialog(
                        host, "Proporção de altura", labels, values, String.valueOf(heightPct),
                        null, null, value -> {
                            try {
                                IosStyleRuntime.writeBodyHeightScalePct(context, Integer.parseInt(value));
                            } catch (NumberFormatException ignored) {
                            }
                            GboardPatchesSettingsContract.refresh(host);
                        })));
        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Estilo iOS", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
