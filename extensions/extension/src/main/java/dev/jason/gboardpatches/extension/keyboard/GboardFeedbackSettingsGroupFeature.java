package dev.jason.gboardpatches.extension.keyboard;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

import dev.jason.gboardpatches.extension.editingaccesspoints.GboardBackspaceRepeatHapticsSettingsFeature;
import dev.jason.gboardpatches.extension.glasspress.GboardGlassPressEffectSettingsFeature;
import dev.jason.gboardpatches.extension.keypresshaptics.GboardKeypressHapticsSettingsFeature;
import dev.jason.gboardpatches.extension.settings.GboardFeatureGroup;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;

/** Unified Section 4: Feedback (haptics and tactile/visual press effects). */
public final class GboardFeedbackSettingsGroupFeature
        implements GboardPatchesSettingsContract.Feature {
    private final GboardFeatureGroup delegate;

    public GboardFeedbackSettingsGroupFeature(Context context) {
        delegate = new GboardFeatureGroup(
                "Feedback",
                "Haptics de teclas, Backspace Repeat Haptics e Glass Press Effect.",
                "Gboard",
                "Ajustes de resposta tátil e visual ao toque das teclas.",
                "Nenhum recurso de feedback disponível",
                "Esta compilação não inclui recursos de feedback.",
                Arrays.asList(
                        new GboardKeypressHapticsSettingsFeature(context),
                        new GboardBackspaceRepeatHapticsSettingsFeature(),
                        new GboardGlassPressEffectSettingsFeature()));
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
