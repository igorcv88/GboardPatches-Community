package dev.jason.gboardpatches.extension.keyboard;

import android.content.Context;

import java.util.Arrays;
import java.util.List;

import dev.jason.gboardpatches.extension.calculator.GboardCalculatorSettingsFeature;
import dev.jason.gboardpatches.extension.clipboard.GboardClipboardSettingsFeature;
import dev.jason.gboardpatches.extension.cursortrackpad.GboardCursorTrackpadSettingsFeature;
import dev.jason.gboardpatches.extension.customholdpopups.GboardCustomHoldPopupsSettingsFeature;
import dev.jason.gboardpatches.extension.editingaccesspoints.GboardEditingAccessPointsSettingsFeature;
import dev.jason.gboardpatches.extension.hidelongpressaccents.GboardHideLongPressAccentsSettingsFeature;
import dev.jason.gboardpatches.extension.longpressquickactions.GboardLongPressQuickActionsSettingsFeature;
import dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoSettingsFeature;
import dev.jason.gboardpatches.extension.ocr.GboardOcrSettingsFeature;
import dev.jason.gboardpatches.extension.secondtoolbar.SecondToolbarFeature;
import dev.jason.gboardpatches.extension.settings.GboardFeatureGroup;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.shiftdelete.GboardShiftDeleteSettingsFeature;
import dev.jason.gboardpatches.extension.swipedismiss.GboardSwipeDismissSettingsFeature;
import dev.jason.gboardpatches.extension.toprowswipe.GboardTopRowSwipeSettingsFeature;
import dev.jason.gboardpatches.extension.toprowswipe.Snippets;
import dev.jason.gboardpatches.extension.websearch.GboardFloatingWebSearchSettingsFeature;
import dev.jason.gboardpatches.extension.accesspointcount.GboardAccessPointCountSettingsFeature;

/** Unified Section 2: Digitação e produtividade. */
public final class GboardKeyboardToolsSettingsGroupFeature
        implements GboardPatchesSettingsContract.Feature {
    private final GboardFeatureGroup delegate;

    public GboardKeyboardToolsSettingsGroupFeature(Context context) {
        delegate = new GboardFeatureGroup(
                "Digitação e produtividade",
                "Clipboard, Clean Links, barra de edição, atalhos, gestos e assistentes de digitação.",
                "Gboard",
                "Ferramentas de produtividade, área de transferência e assistentes de digitação.",
                "Nenhum recurso de produtividade disponível",
                "Esta compilação não inclui recursos de produtividade.",
                Arrays.asList(
                        new GboardClipboardSettingsFeature(),
                        new GboardEditingAccessPointsSettingsFeature(context),
                        new SecondToolbarFeature(),
                        new GboardLongPressQuickActionsSettingsFeature(context),
                        new GboardAccessPointCountSettingsFeature(context),
                        new Snippets(),
                        new GboardEnglishUppercaseToggleSettingsFeature(context),
                        new GboardCustomHoldPopupsSettingsFeature(context),
                        new GboardTopRowSwipeSettingsFeature(context),
                        new GboardCursorTrackpadSettingsFeature(context),
                        new GboardShiftDeleteSettingsFeature(context),
                        new GboardSwipeDismissSettingsFeature(context),
                        new GboardHideLongPressAccentsSettingsFeature(context),
                        new GboardOcrSettingsFeature(context),
                        new GboardFloatingWebSearchSettingsFeature(context),
                        new GboardManualIncognitoSettingsFeature(context),
                        new GboardCalculatorSettingsFeature(context)));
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
