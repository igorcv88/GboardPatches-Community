package dev.jason.gboardpatches.extension.settings;

import android.content.Context;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.jason.gboardpatches.extension.keyboard.GboardAdvancedSettingsGroupFeature;
import dev.jason.gboardpatches.extension.keyboard.GboardAiVoiceSettingsGroupFeature;
import dev.jason.gboardpatches.extension.keyboard.GboardFeedbackSettingsGroupFeature;
import dev.jason.gboardpatches.extension.keyboard.GboardKeyboardLayoutSettingsGroupFeature;
import dev.jason.gboardpatches.extension.keyboard.GboardKeyboardToolsSettingsGroupFeature;
import dev.jason.gboardpatches.extension.keyboardstyle.StyleDeprecationMigrator;

/**
 * Root registry organized into 5 cohesive native Community sections:
 * <ol>
 *   <li>Voz e inteligência artificial (direct 1-tap access to Rambler + Writing Tools)</li>
 *   <li>Digitação e produtividade</li>
 *   <li>Aparência</li>
 *   <li>Feedback</li>
 *   <li>Avançado</li>
 * </ol>
 */
public final class GboardPatchesSettingsFeatureRegistry {
    private static final String TAG = "GboardPatches";

    private GboardPatchesSettingsFeatureRegistry() {
    }

    public static List<GboardPatchesSettingsContract.Feature> features(Context context) {
        StyleDeprecationMigrator.migrateIfNeeded(context);
        List<GboardPatchesSettingsContract.Feature> features =
                new ArrayList<GboardPatchesSettingsContract.Feature>();
        addIfAvailable(context, features, new GboardAiVoiceSettingsGroupFeature(context));
        addIfAvailable(context, features, new GboardKeyboardToolsSettingsGroupFeature(context));
        addIfAvailable(context, features, new GboardKeyboardLayoutSettingsGroupFeature(context));
        addIfAvailable(context, features, new GboardFeedbackSettingsGroupFeature(context));
        addIfAvailable(context, features, new GboardAdvancedSettingsGroupFeature(context));
        return Collections.unmodifiableList(features);
    }

    private static void addIfAvailable(Context context,
            List<GboardPatchesSettingsContract.Feature> features,
            GboardPatchesSettingsContract.Feature feature) {
        try {
            if (feature.isAvailable(context)) {
                features.add(feature);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to evaluate feature availability: " + feature.getClass().getName(),
                    throwable);
        }
    }
}
