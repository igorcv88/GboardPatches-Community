package dev.jason.gboardpatches.extension.keyboard;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

import dev.jason.gboardpatches.extension.backuprestore.GboardBackupRestoreSettingsFeature;
import dev.jason.gboardpatches.extension.developeroptions.GboardDeveloperOptionsSettingsFeature;
import dev.jason.gboardpatches.extension.lanftp.settings.GboardLanFtpSettingsFeature;
import dev.jason.gboardpatches.extension.settings.GboardFeatureGroup;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settingshomepage.GboardSettingsHomepageSettingsFeature;

/** Unified Section 5: Avançado (backup, FTP, settings homepage, developer options & flag editor). */
public final class GboardAdvancedSettingsGroupFeature
        implements GboardPatchesSettingsContract.Feature {
    private final GboardFeatureGroup delegate;

    public GboardAdvancedSettingsGroupFeature(Context context) {
        delegate = new GboardFeatureGroup(
                "Avançado",
                "Backup e restauração, FTP local, página inicial e opções do desenvolvedor.",
                "Gboard",
                "Ferramentas avançadas, backup de preferências e diagnóstico do build.",
                "Nenhum recurso avançado disponível",
                "Esta compilação não inclui recursos avançados.",
                Arrays.asList(
                        new GboardBackupRestoreSettingsFeature(context),
                        new GboardLanFtpSettingsFeature(context),
                        new GboardSettingsHomepageSettingsFeature(),
                        new GboardDeveloperOptionsSettingsFeature(context)));
    }

    @Override
    public String getEntryTitle() {
        return delegate.getEntryTitle();
    }

    @Override
    public String getEntrySummary() {
        return delegate.getEntrySummary();
    }

    @Override
    public boolean isAvailable(Context context) {
        return delegate.isAvailable(context);
    }

    @Override
    public List<GboardPatchesSettingsContract.Feature> getNavigationChildren() {
        return delegate.getNavigationChildren();
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        return delegate.buildScreen(host);
    }
}
