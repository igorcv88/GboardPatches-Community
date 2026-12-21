package dev.jason.gboardpatches.extension.expressive;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Top-level Expressive Keyboard master toggle and full-feature Hub Page. */
public final class GboardExpressiveKeyboardFeature
        implements GboardPatchesSettingsContract.Feature {
    private final String title;
    private final String summary;
    private final String badge;
    private final String toggleTitle;
    private final String toggleSummary;
    private final List<GboardPatchesSettingsContract.Feature> subPages;

    public GboardExpressiveKeyboardFeature(Context context) {
        this.title = "Expressive Keyboard";
        this.summary = "Estilos Material 3 Expressive, formas de tecla, shaders, sons e mods QuickJS";
        this.badge = "Gboard Patches";
        this.toggleTitle = "Ativar Expressive Keyboard";
        this.toggleSummary = "Seleciona o Expressive Keyboard como estilo ativo no seletor de estilo do teclado.";
        this.subPages = Collections.unmodifiableList(
                ExpressiveSettingsSubPages.allSubPages(context));
    }

    @Override
    public String getEntryTitle() {
        return title;
    }

    @Override
    public String getEntrySummary() {
        return summary;
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(context,
                GboardPatchesFeatureAvailability.FEATURE_EXPRESSIVE_KEYBOARD);
    }

    @Override
    public List<GboardPatchesSettingsContract.Feature> getNavigationChildren() {
        return subPages;
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences prefs = ExpressiveSettings.preferences(context);
        ExpressiveConfig.Snapshot snap = ExpressiveSettings.readSnapshot(prefs);
        boolean enabled = snap.enabled;

        GboardPatchesSettingsContract.ToggleRow masterToggle =
                new GboardPatchesSettingsContract.ToggleRow(
                        toggleTitle,
                        toggleSummary,
                        true,
                        enabled,
                        next -> {
                            ExpressiveSettings.setEnabled(prefs, next);
                            GboardPatchesSettingsContract.refresh(host);
                        });

        List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();
        sections.add(new GboardPatchesSettingsContract.Section(
                "Expressive Keyboard",
                Collections.singletonList(masterToggle)));

        if (!enabled) {
            sections.add(new GboardPatchesSettingsContract.Section(
                    "Status",
                    Collections.singletonList(new GboardPatchesSettingsContract.InfoRow(
                            "Ative o interruptor acima ou selecione Expressive Keyboard em Estilo do teclado",
                            "Inclui 9 estilos de design, 36 formas de tecla, Liquid Glass, fundos, fontes, sons sintetizados, shaders OpenGL e mods QuickJS.",
                            true))));
            return new GboardPatchesSettingsContract.Screen(
                    title, badge, title, summary,
                    Collections.emptyList(), sections,
                    GboardPatchesSettingsContract.RefreshPolicy.none(),
                    GboardPatchesSettingsContract.PanelStyle.FLAT);
        }

        sections.add(new GboardPatchesSettingsContract.Section(
                "Quick Style Picker · " + snap.designStyle.title,
                Collections.singletonList(new GboardPatchesSettingsContract.CustomViewRow(
                        ExpressiveStyleCarouselView::create))));

        List<GboardPatchesSettingsContract.Row> featureRows = new ArrayList<>();
        for (GboardPatchesSettingsContract.Feature subPage : subPages) {
            featureRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    subPage.getEntryTitle(),
                    subPage.getEntrySummary(),
                    true,
                    () -> GboardPatchesSettingsContract.openFeature(host, subPage)));
        }
        sections.add(new GboardPatchesSettingsContract.Section(
                "All Expressive Features", featureRows));

        return new GboardPatchesSettingsContract.Screen(
                title, badge, title,
                "Active style: " + snap.designStyle.title + " · Shape: " + snap.shapePreset.title,
                Collections.emptyList(), sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
