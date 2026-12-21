package dev.jason.gboardpatches.extension.clipboard.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ClipboardManager;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public final class ClipboardLinksCopyFullTest {
    private static final String AD =
            "https://www.google.com/aclk?sa=l&ai=abc&adurl=https%3A%2F%2Fshop.example.com%2Fp%3Fkeep%3D1";

    @Test
    public void copyFullRestoresTheOriginalUrlToTheClipboard() {
        Context context = RuntimeEnvironment.getApplication();
        assertTrue(ClipboardLinks.copyFull(context, AD));
        ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals(AD, manager.getPrimaryClip().getItemAt(0).getText().toString());
    }

    @Test
    public void onlyCleanableLinksOfferTheAction() {
        assertTrue(ClipboardLinks.hasCleanForm(AD));
        assertFalse(ClipboardLinks.hasCleanForm("just some text"));
        assertFalse(ClipboardLinks.hasCleanForm("https://example.com/page"));
    }
}
