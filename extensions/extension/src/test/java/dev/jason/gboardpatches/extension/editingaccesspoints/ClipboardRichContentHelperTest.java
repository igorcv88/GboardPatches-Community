package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.content.ClipDescription;
import android.net.Uri;
import android.os.Bundle;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class ClipboardRichContentHelperTest {
    @Test
    public void commitContentAddsReadGrantFlagAndForwards() {
        AtomicInteger seenFlags = new AtomicInteger(-1);
        InputConnection raw = new BaseInputConnection(
                new android.view.View(RuntimeEnvironment.getApplication()), false) {
            @Override
            public boolean commitContent(InputContentInfo inputContentInfo, int flags, Bundle opts) {
                seenFlags.set(flags);
                return true;
            }
        };
        InputConnection wrapped = JournalingInputConnection.wrap(raw);
        InputContentInfo info = new InputContentInfo(
                Uri.parse("content://com.example.provider/img.png"),
                new ClipDescription("screenshot", new String[]{"image/png"}));
        assertTrue(wrapped.commitContent(info, 0, null));
        assertEquals(InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, seenFlags.get());
    }

    @Test
    public void mapsMimeTypesToExpectedExtensions() {
        assertEquals(".png", ClipboardRichContentHelper.extensionForMime("image/png"));
        assertEquals(".jpg", ClipboardRichContentHelper.extensionForMime("image/jpeg"));
        assertEquals(".webp", ClipboardRichContentHelper.extensionForMime("image/webp"));
    }
}
