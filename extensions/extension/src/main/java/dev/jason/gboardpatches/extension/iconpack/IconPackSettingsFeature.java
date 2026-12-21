package dev.jason.gboardpatches.extension.iconpack;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Community settings page for Keyboard Icon Packs (C5 / ID 65). Independent of C0 style. */
public final class IconPackSettingsFeature implements GboardPatchesSettingsContract.Feature {
    private static final String TITLE = "Pacotes de ícones";
    private static final String SUMMARY = "Aplica pacotes de ícones (.wmicons.zip) independentemente do estilo do teclado";

    public IconPackSettingsFeature(Context ignored) {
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
                context, GboardPatchesFeatureAvailability.FEATURE_ICON_PACKS);
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(GboardPatchesSettingsContract.FeatureHost host) {
        Context context = host.getContext();
        boolean enabled = KeyboardIconPackRuntime.isEnabled(context);
        String packName = KeyboardIconPackRuntime.activePackName(context);
        int count = KeyboardIconPackRuntime.iconCount(context);
        String statusSummary = packName != null && count > 0
                ? "Pacote ativo: " + packName + " (" + count + " ícones)"
                : "Nenhum pacote importado em files/iconpacks/. Importe um .wmicons.zip pelo Theme Builder.";

        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Ativar pacote de ícones",
                "Funciona com estilo Nativo, Frosted Glass e outros estilos compatíveis.",
                true,
                enabled,
                next -> {
                    KeyboardIconPackRuntime.setEnabled(context, next);
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.InfoRow("Status do pacote", statusSummary, true));
        rows.add(new GboardPatchesSettingsContract.CommandRow(
                "Recarregar pacote de ícones",
                "Limpa o cache de bitmaps e recarrega o pacote ativo do disco.",
                true,
                () -> {
                    KeyboardIconPackRuntime.reload();
                    GboardPatchesSettingsContract.showMessage(host, "Cache de ícones recarregado");
                    GboardPatchesSettingsContract.refresh(host);
                }));
        rows.add(new GboardPatchesSettingsContract.CommandRow(
                "Remover pacote ativo",
                "Remove active.wmicons.zip e volta aos ícones nativos do Gboard.",
                packName != null,
                () -> {
                    File active = KeyboardIconPackRuntime.activePackFile(context);
                    if (active.exists()) {
                        active.delete();
                    }
                    File nameFile = new File(KeyboardIconPackRuntime.packDirectory(context),
                            KeyboardIconPackRuntime.ACTIVE_NAME_FILE);
                    if (nameFile.exists()) {
                        nameFile.delete();
                    }
                    KeyboardIconPackRuntime.reload();
                    GboardPatchesSettingsContract.showMessage(host, "Pacote de ícones removido");
                    GboardPatchesSettingsContract.refresh(host);
                }));
        return new GboardPatchesSettingsContract.Screen(
                TITLE, "Gboard Patches", TITLE, SUMMARY,
                Collections.emptyList(),
                Collections.singletonList(new GboardPatchesSettingsContract.Section("Pacotes de ícones", rows)),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT);
    }
}
