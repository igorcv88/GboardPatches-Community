/* Ported and adapted from GinType (GPLv3). */
package dev.jason.gboardpatches.extension.customholdpopups;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for Custom Hold Popups (C1 / ID 21). */
public final class GboardCustomHoldPopupsSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Popups de toque longo";
    private static final String SUMMARY = "Personalize os símbolos exibidos ao segurar teclas (compatível com acentos nativos)";

    public GboardCustomHoldPopupsSettingsFeature(Context ignored) {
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
                context, GboardPatchesFeatureAvailability.FEATURE_CUSTOM_HOLD_POPUPS);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean enabled = GboardCustomHoldPopupsSettings.readEnabled(prefs);
        boolean locked = GboardCustomHoldPopupsSettings.readLockKeys(prefs);
        int holdMs = GboardCustomHoldPopupsSettings.readHoldDurationMs(prefs);
        List<GboardCustomHoldPopupsSettings.CustomEntry> entries =
                GboardCustomHoldPopupsSettings.listAllCustomEntries(prefs);

        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Ativar popups de toque longo personalizados",
                "Adiciona o botão ✎ nos popups das teclas para incluir ou editar símbolos.",
                true,
                enabled,
                next -> {
                    GboardCustomHoldPopupsSettings.writeEnabled(prefs, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Bloquear edição direta no teclado",
                "Oculta o botão ✎ e desativa segurar para editar nos popups.",
                enabled,
                locked,
                next -> {
                    GboardCustomHoldPopupsSettings.writeLockKeys(prefs, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.InfoRow(
                "Tempo de espera para editar",
                holdMs + " ms · " + entries.size() + " regra(s) personalizada(s) salva(s).",
                true));
        if (!entries.isEmpty()) {
            rows.add(new GboardPatchesSettingsContract.CommandRow(
                    "Limpar todas as personalizações",
                    "Remove todas as regras de popup customizado e restaura os símbolos padrão.",
                    true,
                    () -> {
                        GboardCustomHoldPopupsSettings.resetAllCustomBindings(prefs);
                        GboardPatchesSettingsContract.showMessage(host, "Regras de popup restauradas");
                        GboardPatchesSettingsContract.refresh(host);
                    }));
        }

        List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();
        sections.add(new GboardPatchesSettingsContract.Section("Configurações", rows));

        if (!entries.isEmpty()) {
            List<GboardPatchesSettingsContract.Row> ruleRows = new ArrayList<>();
            for (GboardCustomHoldPopupsSettings.CustomEntry entry : entries) {
                String label = entry.baseKey.toUpperCase() + " → " + entry.replacementSymbol;
                String desc = entry.userAdded
                        ? "Símbolo adicionado pelo usuário (toque para remover)"
                        : "Substitui padrão '" + entry.originalSymbol + "' (toque para restaurar)";
                ruleRows.add(new GboardPatchesSettingsContract.CommandRow(
                        label,
                        desc,
                        true,
                        () -> {
                            if (entry.userAdded) {
                                GboardCustomHoldPopupsSettings.deleteAddedSymbol(
                                        prefs, entry.baseKey, entry.addedIndex, entry.replacementSymbol);
                            } else {
                                GboardCustomHoldPopupsSettings.resetModifiedDefaultSymbol(
                                        prefs, entry.baseKey, entry.originalSymbol);
                            }
                            GboardPatchesSettingsContract.refresh(host);
                        }));
            }
            sections.add(new GboardPatchesSettingsContract.Section("Regras salvas", ruleRows));
        }

        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                sections,
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
