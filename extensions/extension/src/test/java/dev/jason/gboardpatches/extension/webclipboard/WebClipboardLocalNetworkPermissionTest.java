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

    @Test public void grantAndRevocationAreRecheckedOnTheSameContext() {
        boolean[] granted = {false};
        android.content.Context context = new android.content.ContextWrapper(null) {
            @Override public android.content.pm.ApplicationInfo getApplicationInfo() {
                android.content.pm.ApplicationInfo info = new android.content.pm.ApplicationInfo();
                info.targetSdkVersion = 37;
                return info;
            }
            @Override public int checkSelfPermission(String permission) {
                return WebClipboardLocalNetworkPermission.NAME.equals(permission) && granted[0]
                        ? android.content.pm.PackageManager.PERMISSION_GRANTED
                        : android.content.pm.PackageManager.PERMISSION_DENIED;
            }
        };
        assertFalse(WebClipboardLocalNetworkPermission.isGranted(context, 37));
        granted[0] = true;
        assertTrue(WebClipboardLocalNetworkPermission.isGranted(context, 37));
        granted[0] = false;
        assertFalse(WebClipboardLocalNetworkPermission.isGranted(context, 37));
        assertTrue(WebClipboardLocalNetworkPermission.isGranted(context, 36));
    }

    @Test public void target37RequiresRuntimeLanGrantOnlyOnAndroid17OrLater() {
        assertTrue(WebClipboardLocalNetworkPermission.isRequired(37,37));
        assertTrue(WebClipboardLocalNetworkPermission.isRequired(38,38));
        assertFalse(WebClipboardLocalNetworkPermission.isRequired(36,37));
        assertFalse(WebClipboardLocalNetworkPermission.isRequired(37,36));
    }
    @Test public void missingContextFailsClosed(){assertFalse(WebClipboardLocalNetworkPermission.isGranted(null));}
}
