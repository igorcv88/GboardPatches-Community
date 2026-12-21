package dev.jason.gboardpatches.extension.keyboardstyle;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Keyboard style": one place to pick the keyboard's look. Styles are alternatives, so choosing
 * one switches the others off; per-style options stay on the style's own page.
 */
public final class KeyboardStyleSettingsFeature implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Estilo do teclado";
    private static final String SUMMARY = "Escolha um único estilo visual. Selecionar um desativa automaticamente os demais.";

    public KeyboardStyleSettingsFeature(Context ignored) {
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
        return !available(context).isEmpty();
    }

    /** Styles whose patch is present on this Gboard (Native is always offered). */
    static List<KeyboardStyle> available(Context context) {
        List<KeyboardStyle> styles = new ArrayList<>();
        styles.add(KeyboardStyle.NATIVE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_FROSTED_GLASS)) {
            styles.add(KeyboardStyle.FROSTED_GLASS);
        }
        if (GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_EXPRESSIVE_LOOK)) {
            styles.add(KeyboardStyle.MATERIAL3_EXPRESSIVE);
        }
        if (GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_EXPRESSIVE_KEYBOARD)) {
            styles.add(KeyboardStyle.EXPRESSIVE_KEYBOARD);
        }
        if (GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_THEME_BUILDER)) {
            styles.add(KeyboardStyle.THEME_BUILDER);
        }
        if (GboardPatchesFeatureAvailability.hasFeature(
                context, GboardPatchesFeatureAvailability.FEATURE_IOS_STYLE)) {
            styles.add(KeyboardStyle.IOS_STYLE);
        }
        return styles.size() > 1 ? styles : Collections.emptyList();
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences preferences = GboardPatchesSettings.preferences(context);
        List<KeyboardStyle> styles = available(context);
        KeyboardStyle current = KeyboardStyleSettings.effective(
                preferences, GboardFrostedGlassSettings.readEnabled(preferences));
        String[] labels = new String[styles.size()];
        String[] values = new String[styles.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = styles.get(i).title;
            values[i] = styles.get(i).id;
        }
        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.SelectorRow(
                "Estilo ativo: " + current.title,
                "Apenas um estilo atua por vez. Escolher Nativo preserva o tema customizado do Gboard.",
                current.title, true,
                () -> GboardPatchesSettingsContract.showChoiceDialog(host, TITLE, labels, values,
                        current.id, null, null, value -> select(host, context, KeyboardStyle.fromId(value)))));
        rows.add(new GboardPatchesSettingsContract.InfoRow("Ajustes específicos e efeitos independentes",
                "Opções de cada estilo ficam na sua própria página. Efeitos de toque, pacotes de ícones, chips e animações funcionam independentemente do estilo.",
                true));
        return new GboardPatchesSettingsContract.Screen(TITLE, "Gboard Patches", TITLE,
                "Estilo ativo: " + current.title + " · " + SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Estilo do teclado", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }

    private static void select(GboardPatchesSettingsContract.FeatureHost host, Context context,
            KeyboardStyle style) {
        if (style == null) {
            return;
        }
        boolean saved;
        if (style == KeyboardStyle.FROSTED_GLASS) {
            saved = GboardFrostedGlassSettings.writeEnabled(context, true);
        } else if (style == KeyboardStyle.EXPRESSIVE_KEYBOARD) {
            dev.jason.gboardpatches.extension.expressive.ExpressiveSettings.setEnabled(
                    GboardPatchesSettings.preferences(context), true);
            saved = true;
        } else if (style == KeyboardStyle.THEME_BUILDER) {
            dev.jason.gboardpatches.extension.themebuilder.KeyboardThemeRuntime.setEnabled(context, true);
            saved = true;
        } else if (style == KeyboardStyle.IOS_STYLE) {
            dev.jason.gboardpatches.extension.iosstyle.IosStyleRuntime.setEnabled(context, true);
            saved = true;
        } else {
            saved = KeyboardStyleSettings.write(GboardPatchesSettings.preferences(context).edit(), style);
        }
        if (!saved) {
            GboardPatchesSettingsContract.showMessage(host, "Could not save the keyboard style");
            return;
        }
        GboardPatchesSettingsContract.refresh(host);
        if (dev.jason.gboardpatches.extension.rambler.RamblerCaptureMonitor.isActive()) {
            GboardPatchesSettingsContract.showMessage(
                    host, "Estilo salvo. Será aplicado assim que o ditado atual terminar.");
            return;
        }
        if (host instanceof GboardPatchesSettingsContract.Host) {
            try {
                ((GboardPatchesSettingsContract.Host) host).requestTargetRestart();
            } catch (Throwable ignored) {
                // The next keyboard lifecycle picks up the persisted style.
            }
        }
    }
}
