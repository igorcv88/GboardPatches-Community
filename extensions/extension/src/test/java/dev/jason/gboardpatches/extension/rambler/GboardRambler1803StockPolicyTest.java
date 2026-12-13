package dev.jason.gboardpatches.extension.rambler;

import org.junit.After;
import org.junit.Assert;
import org.junit.Test;

public final class GboardRambler1803StockPolicyTest {
    @After
    public void tearDown() {
        GboardRambler1803OfficialSelectionRuntime.resetForTests();
    }

    @Test
    public void formalBooleanAndLongFlagsRetainTheirTypes() {
        Assert.assertSame(Boolean.TRUE,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.SHOW_RAMBLER_DICT_SETTINGS_FLAG,
                        Boolean.FALSE));
        Assert.assertEquals(Long.valueOf(2L),
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.AD_ACTIVATION_TYPE_FLAG,
                        Long.valueOf(0L)));
        Integer wrongType = Integer.valueOf(2);
        Assert.assertSame(wrongType,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.AD_ACTIVATION_TYPE_FLAG,
                        wrongType));
    }

    @Test
    public void deactivationDelayIsRaisedToTheRotationGrace() {
        String flag = GboardRambler1803StockPolicy.AGENTIC_DICTATION_DEACTIVATION_DELAY_MS_FLAG;
        Assert.assertTrue(GboardRambler1803StockPolicy.isTargetFlagName(flag));
        Assert.assertEquals(Long.valueOf(250L),
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(flag, Long.valueOf(0L)));
        Assert.assertEquals(Long.valueOf(400L),
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(flag, Long.valueOf(400L)));
    }

    @Test
    public void ramblerSelectionIsKeptForTheProcessAndIgnoredInVoiceSettings() {
        GboardRambler1803OfficialSelectionRuntime.updateOfficialSelection(true);
        GboardRambler1803OfficialSelectionRuntime.enterVoiceSettingsScope();
        try {
            Assert.assertFalse(GboardRambler1803OfficialSelectionRuntime.isRamblerSelectedForProcess());
        } finally {
            GboardRambler1803OfficialSelectionRuntime.exitVoiceSettingsScope();
        }
        Assert.assertTrue(GboardRambler1803OfficialSelectionRuntime.isRamblerSelectedForProcess());
        GboardRambler1803OfficialSelectionRuntime.updateOfficialSelection(false);
        Assert.assertTrue(GboardRambler1803OfficialSelectionRuntime.isRamblerSelectedForProcess());
    }

    @Test
    public void unknownSelectionIsKeptAsNotRambler() {
        Assert.assertFalse(GboardRambler1803OfficialSelectionRuntime.isRamblerSelectedForProcess());
        GboardRambler1803OfficialSelectionRuntime.updateOfficialSelection(true);
        Assert.assertFalse(GboardRambler1803OfficialSelectionRuntime.isRamblerSelectedForProcess());
    }

    @Test
    public void agenticCapabilityFollowsOfficialSelectionAndScopes() {
        GboardRambler1803OfficialSelectionRuntime.updateOfficialSelection(false);
        Assert.assertSame(Boolean.FALSE,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.ENABLE_AGENTIC_DICTATION_FLAG,
                        Boolean.FALSE));

        GboardRambler1803OfficialSelectionRuntime.enterVoiceSettingsScope();
        Assert.assertSame(Boolean.TRUE,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.ENABLE_AGENTIC_DICTATION_FLAG,
                        Boolean.FALSE));
        GboardRambler1803OfficialSelectionRuntime.exitVoiceSettingsScope();

        GboardRambler1803OfficialSelectionRuntime.updateOfficialSelection(true);
        Assert.assertSame(Boolean.TRUE,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.ENABLE_AGENTIC_DICTATION_FLAG,
                        Boolean.FALSE));
        GboardRambler1803OfficialSelectionRuntime.enterDefaultSelectionSuppression();
        Assert.assertSame(Boolean.FALSE,
                GboardRambler1803StockPolicy.maybeForceStockRouteValue(
                        GboardRambler1803StockPolicy.ENABLE_AGENTIC_DICTATION_FLAG,
                        Boolean.FALSE));
    }
}
