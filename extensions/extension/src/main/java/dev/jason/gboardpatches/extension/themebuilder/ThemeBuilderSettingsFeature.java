package dev.jason.gboardpatches.extension.themebuilder;

import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for Theme Builder (C3 / ID 52). */
public final class ThemeBuilderSettingsFeature implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Theme Builder";
    private static final String SUMMARY = "Crie temas personalizados com cores, bordas, fontes e skins de teclas";

    public ThemeBuilderSettingsFeature(Context ignored) {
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
                context, GboardPatchesFeatureAvailability.FEATURE_THEME_BUILDER);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        boolean active = KeyboardThemeRuntime.isActive(context);
        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Ativar Theme Builder",
                "Seleciona o Theme Builder como estilo ativo no seletor de estilo do teclado.",
                true,
                active,
                next -> {
                    KeyboardThemeRuntime.setEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.CommandRow(
                "Abrir editor do Theme Builder",
                "Personalize cores de fundo, teclas, modificadores, Enter, raio dos cantos e fontes.",
                true,
                () -> {
                    try {
                        Intent intent = new Intent(context, KeyboardThemeStudioActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(intent);
                    } catch (Throwable e) {
                        GboardPatchesSettingsContract.showMessage(host, "Não foi possível abrir o Theme Builder");
                    }
                }));
        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Theme Builder", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
