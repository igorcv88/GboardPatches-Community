package dev.jason.gboardpatches.extension.advancedvoice;

import org.junit.Assert;
import org.junit.Test;

public final class GboardAdvancedVoice1803StockPolicyTest {
    private static final String[] FLAGS = new String[] {
            GboardAdvancedVoice1803StockPolicy.ENABLE_NGA_FLAG,
            GboardAdvancedVoice1803StockPolicy.ENABLE_ADVANCED_FEATURES_FLAG,
            GboardAdvancedVoice1803StockPolicy.ENABLE_DICTATION_SPLIT_INSTALL_FLAG,
            GboardAdvancedVoice1803StockPolicy.HANDLE_FALLBACK_INSIDE_SD_STACK_FLAG,
            GboardAdvancedVoice1803StockPolicy.ENABLE_STICKY_MIC_BACKGROUND_FLAG,
            GboardAdvancedVoice1803StockPolicy.ENABLE_SODA_LONGFORM_EXPERIMENT_FLAG,
            GboardAdvancedVoice1803StockPolicy.ENABLE_S3_AS_FALLBACK_FLAG,
            GboardAdvancedVoice1803StockPolicy.CACHE_AND_COALESCE_SBG_AVAILABILITY_CHECKS_FLAG
    };

    @Test
    public void eightFormalBooleanFlagsAreEnabledWithStrictTyping() {
        for (String flag : FLAGS) {
            Assert.assertSame(Boolean.TRUE,
                    GboardAdvancedVoice1803StockPolicy.maybeForceStockFlag(
                            flag, Boolean.FALSE));
        }
        Object wrongType = "false";
        Assert.assertSame(wrongType,
                GboardAdvancedVoice1803StockPolicy.maybeForceStockFlag(
                        FLAGS[0], wrongType));
        Assert.assertFalse(GboardAdvancedVoice1803StockPolicy.isTargetFlagName(
                "immediately_end_dictation_on_keyboard_hidden"));
    }

    @Test
    public void ramblerSelectionKeepsEveryStockValue() {
        for (String flag : FLAGS) {
            Assert.assertSame(Boolean.FALSE,
                    GboardAdvancedVoice1803StockPolicy.maybeForceStockFlag(
                            flag, Boolean.FALSE, true));
        }
    }
}
