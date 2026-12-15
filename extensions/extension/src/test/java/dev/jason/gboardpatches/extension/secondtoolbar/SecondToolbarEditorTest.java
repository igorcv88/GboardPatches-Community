package dev.jason.gboardpatches.extension.secondtoolbar;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.ViewGroup;
import android.widget.ImageView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.List;

import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarConfig.*;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarSettings.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class SecondToolbarEditorTest {
    private final List<String> saved = List.of("clipboard", "legacy_script", PIN_TOKEN);
    private Activity activity;
    private SecondToolbarEditor editor;
    private AlertDialog dialog;
    private int refreshes;

    @Before public void openEditor() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        assertTrue(writeSelectedTokens(activity, saved));
        assertTrue(writeDiscoveredCatalogJson(activity, serializeCatalogJson(List.of(
                new CatalogEntry("clipboard", "Clipboard", 123, "missing_drawable"),
                new CatalogEntry("snippet", "Snippet", 0, "")))));
        editor = new SecondToolbarEditor(activity);
        dialog = editor.show(() -> refreshes++);
    }

    @Test public void dropAndRemovalAreDiscardedOnCancel() {
        editor.move(PIN_TOKEN, 0);
        assertEquals(PIN_TOKEN, editor.getItem(1));
        ViewGroup row = (ViewGroup) editor.getView(2, null, null);
        assertNotNull(((ImageView) row.getChildAt(0)).getDrawable());
        row.getChildAt(row.getChildCount() - 1).performClick();
        assertEquals("legacy_script", editor.getItem(2));
        assertEquals("clipboard", editor.getItem(4));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertEquals(saved, read(preferencesOrNull(activity)).selectedTokens);
        assertEquals(0, refreshes);
    }

    @Test public void savePublishesDropOrderAndAddedAction() {
        editor.move("clipboard", 2);
        editor.move("legacy_script", -1);
        ViewGroup row = (ViewGroup) editor.getView(5, null, null);
        row.getChildAt(row.getChildCount() - 1).performClick();
        assertEquals(saved, read(preferencesOrNull(activity)).selectedTokens);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals(List.of("legacy_script", PIN_TOKEN, "clipboard", "snippet"),
                read(preferencesOrNull(activity)).selectedTokens);
        assertEquals(1, refreshes);
    }

    @Test public void resetIsEditableUntilConfirmed() {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        assertTrue(dialog.isShowing());
        assertEquals(saved, read(preferencesOrNull(activity)).selectedTokens);
        for (int i = 0; i < defaultTokens().size(); i++) {
            assertEquals(defaultTokens().get(i), editor.getItem(i + 1));
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals(defaultTokens(), read(preferencesOrNull(activity)).selectedTokens);
    }
}
