package dev.jason.gboardpatches.extension.amoled;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettings;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Native Community settings page for pure-black AMOLED Gboard settings rows (dark mode only). */
public final class GboardAmoledSettingsFeature implements GboardPatchesSettingsContract.Feature {
    @Override
    public String getEntryTitle() {
        return "AMOLED";
    }

    @Override
    public String getEntrySummary() {
        return "Fundo preto puro nas configurações do Gboard em modo escuro.";
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        SharedPreferences prefs = GboardPatchesSettings.preferences(context);
        boolean enabled = prefs.getBoolean(AmoledSettingsRuntime.PREF_ENABLED, false);
        GboardPatchesSettingsContract.ToggleRow toggle = new GboardPatchesSettingsContract.ToggleRow(
                "Ativar AMOLED nas configurações",
                "Aplica preto puro nas linhas de configuração do Gboard quando o tema escuro estiver ativo. Reabra as configurações para aplicar.",
                true,
                enabled,
                value -> {
                    if (!prefs.edit().putBoolean(AmoledSettingsRuntime.PREF_ENABLED, value).commit()) {
                        throw new IllegalStateException("Unable to save AMOLED setting");
                    }
                });
        GboardPatchesSettingsContract.Section section = new GboardPatchesSettingsContract.Section(
                "Aparência escura",
                null,
                GboardPatchesSettingsContract.SectionStyle.DEFAULT,
                Collections.singletonList(toggle));
        return new GboardPatchesSettingsContract.Screen(
                getEntryTitle(),
                "Aparência",
                getEntryTitle(),
                getEntrySummary(),
                Collections.emptyList(),
                Collections.singletonList(section),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
