package dev.jason.gboardpatches.extension.keyboard;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

import dev.jason.gboardpatches.extension.accessibilitylayout.GboardAccessibilityLayoutSettingsFeature;
import dev.jason.gboardpatches.extension.amoled.GboardAmoledSettingsFeature;
import dev.jason.gboardpatches.extension.closeproactivesuggestions.GboardCloseProactiveSuggestionsSettingsFeature;
import dev.jason.gboardpatches.extension.customtheme.GboardCustomThemeSettingsFeature;
import dev.jason.gboardpatches.extension.flowmode.GboardFlowModeSettingsFeature;
import dev.jason.gboardpatches.extension.frostedglass.GboardFrostedGlassSettingsFeature;
import dev.jason.gboardpatches.extension.iconpack.IconPackSettingsFeature;
import dev.jason.gboardpatches.extension.roundedkeyboard.GboardRoundedKeyboardSettingsFeature;
import dev.jason.gboardpatches.extension.settings.GboardFeatureGroup;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.spacebarlogo.GboardSpacebarLogoSettingsFeature;
import dev.jason.gboardpatches.extension.splitkeyboard.GboardSplitKeyboardSettingsFeature;
import dev.jason.gboardpatches.extension.symbolfooter.GboardSymbolFooterOrderSettingsFeature;
import dev.jason.gboardpatches.extension.themebuilder.ThemeBuilderSettingsFeature;
import dev.jason.gboardpatches.extension.toolbarroundchips.GboardSmoothSuggestionsSettingsFeature;
import dev.jason.gboardpatches.extension.toolbarroundchips.GboardToolbarRoundChipsSettingsFeature;
import dev.jason.gboardpatches.extension.zhuyinbottomrow.GboardZhuyinBottomRowWeightSettingsFeature;

/** Unified Section 3: Aparência (themes, Frosted Glass, AMOLED, icons, chips, animations & layout). */
public final class GboardKeyboardLayoutSettingsGroupFeature
        implements GboardPatchesSettingsContract.Feature {
    private final GboardFeatureGroup delegate;

    public GboardKeyboardLayoutSettingsGroupFeature(Context context) {
        delegate = new GboardFeatureGroup(
                "Aparência",
                "Temas importados, Theme Builder, Frosted Glass, AMOLED, pacotes de ícones e animações.",
                "Gboard",
                "Personalização visual, temas, transparência de vidro e layout do teclado.",
                "Nenhum recurso de aparência disponível",
                "Esta compilação não inclui recursos de aparência.",
                Arrays.asList(
                        new GboardCustomThemeSettingsFeature(context),
                        new ThemeBuilderSettingsFeature(context),
                        new GboardFrostedGlassSettingsFeature(context),
                        new GboardAmoledSettingsFeature(),
                        new IconPackSettingsFeature(context),
                        new GboardToolbarRoundChipsSettingsFeature(context),
                        new GboardSmoothSuggestionsSettingsFeature(context),
                        new GboardRoundedKeyboardSettingsFeature(context),
                        new GboardSpacebarLogoSettingsFeature(context),
                        new GboardSymbolFooterOrderSettingsFeature(context),
                        new GboardFlowModeSettingsFeature(context),
                        new GboardCloseProactiveSuggestionsSettingsFeature(context),
                        new GboardSplitKeyboardSettingsFeature(context),
                        new GboardAccessibilityLayoutSettingsFeature(context),
                        new GboardLatinGlobeKeyIgnoreIntervalSettingsFeature(context),
                        new GboardZhuyinBottomRowWeightSettingsFeature(context)));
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
