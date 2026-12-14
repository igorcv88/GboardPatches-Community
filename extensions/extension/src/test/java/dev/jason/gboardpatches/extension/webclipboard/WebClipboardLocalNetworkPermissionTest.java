package dev.jason.gboardpatches.extension.webclipboard;
import org.junit.Test;
import static org.junit.Assert.*;
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=33, manifest=org.robolectric.annotation.Config.NONE)
public final class WebClipboardLocalNetworkPermissionTest {
    @Test public void onlyCheckedTextIsExportedAndUrisAreNeverCoerced() {
        android.content.ClipData clip = android.content.ClipData.newPlainText("label", "sample");
        assertEquals("sample", WebClipboardPreferences.transferText(clip));
        android.os.PersistableBundle flags = new android.os.PersistableBundle();
        flags.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(flags);
        assertNull(WebClipboardPreferences.transferText(clip));
        assertNull(WebClipboardPreferences.transferText(android.content.ClipData.newRawUri(
                "uri", android.net.Uri.parse("content://example/1"))));
        assertNull(WebClipboardPreferences.transferText(null));
    }

    @Test public void target37RequiresRuntimeLanGrantOnlyOnAndroid17OrLater() {
        assertTrue(WebClipboardLocalNetworkPermission.isRequired(37,37));
        assertTrue(WebClipboardLocalNetworkPermission.isRequired(38,38));
        assertFalse(WebClipboardLocalNetworkPermission.isRequired(36,37));
        assertFalse(WebClipboardLocalNetworkPermission.isRequired(37,36));
    }
    @Test public void missingContextFailsClosed(){assertFalse(WebClipboardLocalNetworkPermission.isGranted(null));}
}
