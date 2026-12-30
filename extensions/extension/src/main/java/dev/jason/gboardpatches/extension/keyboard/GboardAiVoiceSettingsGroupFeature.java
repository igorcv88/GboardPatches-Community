package dev.jason.gboardpatches.extension.keyboard;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

import dev.jason.gboardpatches.extension.advancedvoice.GboardAdvancedVoiceSettingsFeature;
import dev.jason.gboardpatches.extension.bluetoothmicrophone.GboardBluetoothMicrophoneSettingsFeature;
import dev.jason.gboardpatches.extension.languagemodels.GboardLanguageModelSettingsFeature;
import dev.jason.gboardpatches.extension.rambler.RamblerSettingsPages;
import dev.jason.gboardpatches.extension.settings.GboardFeatureGroup;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.writingtools.GboardAiWritingToolsSettingsFeature;

/** Unified Section 1: Voz e inteligência artificial (1-tap access to Rambler + Writing Tools). */
public final class GboardAiVoiceSettingsGroupFeature
        implements GboardPatchesSettingsContract.Feature {
    private final GboardFeatureGroup delegate;

    public GboardAiVoiceSettingsGroupFeature(Context context) {
        delegate = new GboardFeatureGroup(
                "Voz e inteligência artificial",
                "Rambler, Writing Tools, reconhecimento de voz avançado, Bluetooth e modelos de linguagem.",
                "Gboard",
                "Ditado inteligente, ferramentas de escrita e recursos de voz.",
                "Nenhum recurso de voz ou IA disponível",
                "Esta compilação não inclui recursos de voz ou IA.",
                Arrays.asList(
                        RamblerSettingsPages.rootFeature(),
                        new GboardAiWritingToolsSettingsFeature(context),
                        RamblerSettingsPages.promptsFeature(),
                        new GboardAdvancedVoiceSettingsFeature(context),
                        new GboardBluetoothMicrophoneSettingsFeature(context),
                        new GboardLanguageModelSettingsFeature(context)));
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
