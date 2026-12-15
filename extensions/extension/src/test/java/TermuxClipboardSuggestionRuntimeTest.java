import android.app.AlertDialog;
import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.BaseInputConnection;
import dev.jason.gboardpatches.extension.clipboard.TermuxClipboardSuggestion;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Tests the production adapter with deliberately small native ABI doubles, not a real Gboard. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
public class TermuxClipboardSuggestionRuntimeTest {
    public static class Ime extends InputMethodService {
        EditorInfo info;
        final List<String> inserted = new ArrayList<>();
        InputConnection connection = new BaseInputConnection(new View(org.robolectric.RuntimeEnvironment.getApplication()), false) {
            @Override public boolean commitText(CharSequence text, int cursor) {
                inserted.add(text.toString()); return false; // An uncertain result must not cause retry.
            }
        };
        @Override public EditorInfo getCurrentInputEditorInfo() { return info; }
        @Override public InputConnection getCurrentInputConnection() { return connection; }
    }
    public static class Helper {
        public EditorInfo m;
        public List<?> k = List.of();
        public boolean o = true; // Normal device context-selection flag; not incognito.
        public Object l;
        int stockClicks;
        public View z(Context context, fqz clip, boolean sensitive, int layout, boolean only, qgi surface, boolean alternate) {
            View view = new View(context);
            view.setMinimumWidth(100); view.setMinimumHeight(48);
            view.setOnClickListener(v -> stockClicks++);
            return view;
        }
    }
    private Ime ime;
    private Helper helper;
    private Object savedManualSession;
    private void manualSession(boolean active, boolean clipboardAllowed) throws Exception {
        Class<?> type = Class.forName("dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoSessionPolicy");
        java.lang.reflect.Constructor<?> ctor = type.getDeclaredConstructor(
                boolean.class, boolean.class, boolean.class, boolean.class, long.class);
        ctor.setAccessible(true);
        java.lang.reflect.Field field = Class.forName("dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime")
                .getDeclaredField("activeSession");
        field.setAccessible(true);
        field.set(null, ctor.newInstance(active, clipboardAllowed, false, false, 1L));
    }
    @Before public void setUp() throws Exception {
        java.lang.reflect.Field session = Class.forName("dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime")
                .getDeclaredField("activeSession");
        session.setAccessible(true); savedManualSession = session.get(null);
        manualSession(false, false);
        TermuxClipboardSuggestion.suspend();
        rbg.latest = null; rbg.host = null; rbg.requests = 0; rbg.defer = false; rbf.clears = 0; odi.disabled = false; rjb.unlocked = true;
        ime = Robolectric.buildService(Ime.class).create().get();
        ime.info = new EditorInfo(); ime.info.packageName = "com.termux";
        helper = new Helper(); helper.m = ime.info;
    }
    @After public void tearDown() throws Exception {
        java.lang.reflect.Field session = Class.forName("dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime")
                .getDeclaredField("activeSession");
        session.setAccessible(true); session.set(null, savedManualSession);
        TermuxClipboardSuggestion.closed(helper); TermuxClipboardSuggestion.suspend();
        if (ime != null) ime.onDestroy();
    }
    private fqz copy(String text, boolean sensitive) {
        fqz clip = new fqz(1, new j$.time.Instant(System.currentTimeMillis()), 0, false, false, sensitive);
        clip.g.a = text; helper.k = List.of(clip); return clip;
    }
    private void open() {
        assertTrue(TermuxClipboardSuggestion.handle(helper));
        TermuxClipboardSuggestion.start(ime);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    @Test public void copyBeforeOpeningShowsNativeChipAndCommitsOnceWithUnicode() {
        copy("olá 🐈‍⬛ 日本語", false); open();
        assertNotNull(rbg.latest);
        View chip = rbg.latest.views.get(0);
        chip.performClick(); chip.performClick();
        assertEquals(List.of("olá 🐈‍⬛ 日本語"), ime.inserted);
        assertEquals(0, helper.stockClicks);
        TermuxClipboardSuggestion.handle(helper);
        assertEquals(1, ime.inserted.size());
    }
    @Test public void ordinaryNativeContextFlagTrueStillPublishesAndPastes() {
        helper.o = true; copy("ordinary context", false); open();
        assertNotNull(rbg.latest);
        rbg.latest.views.get(0).performClick();
        assertEquals(List.of("ordinary context"), ime.inserted);
    }
    @Test public void manualIncognitoSuppressesAutomaticSuggestionEvenWhenClipboardBrowsingIsAllowed() throws Exception {
        manualSession(true, true);
        copy("private", false); open();
        assertNull(rbg.latest); assertTrue(ime.inserted.isEmpty());
    }
    @Test public void manualIncognitoChangeInvalidatesAnAlreadyPublishedSuggestion() throws Exception {
        copy("before privacy change", false); open(); View old = rbg.latest.views.get(0);
        manualSession(true, false); old.performClick();
        assertTrue(ime.inserted.isEmpty());
    }
    @Test public void privateModuleEditorInfoCopySuppressesSuggestion() {
        EditorInfo copy = new EditorInfo(); copy.packageName = "com.termux";
        copy.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING; helper.m = copy;
        copy("private module info", false); open(); assertNull(rbg.latest);
    }
    @Test public void newCopyReplacesOldSuggestionAndInvalidatesItsListener() {
        copy("old", false); open(); View old = rbg.latest.views.get(0);
        copy("new", false); TermuxClipboardSuggestion.handle(helper);
        View latest = rbg.latest.views.get(0);
        old.performClick(); assertTrue(ime.inserted.isEmpty());
        latest.performClick(); assertEquals(List.of("new"), ime.inserted);
    }
    @Test public void leavingAndReturningReleasesOldChipAndRestoresLatestCopy() {
        copy("return", false); open(); View old = rbg.latest.views.get(0);
        TermuxClipboardSuggestion.suspend(); old.performClick();
        assertTrue(ime.inserted.isEmpty());
        TermuxClipboardSuggestion.start(ime); Shadows.shadowOf(Looper.getMainLooper()).idle();
        rbg.latest.views.get(0).performClick(); assertEquals(List.of("return"), ime.inserted);
    }
    @Test public void privateSensitiveEmptyAndLockedSessionsNeverPublish() {
        copy("secret", true); open(); assertNull(rbg.latest);
        copy("ordinary", false); ime.info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        TermuxClipboardSuggestion.handle(helper); assertNull(rbg.latest);
        ime.info.imeOptions = 0; rjb.unlocked = false;
        TermuxClipboardSuggestion.handle(helper); assertNull(rbg.latest);
        rjb.unlocked = true; odi.disabled = true;
        TermuxClipboardSuggestion.handle(helper); assertNull(rbg.latest);
        odi.disabled = false; copy("", false);
        TermuxClipboardSuggestion.handle(helper); assertNull(rbg.latest);
    }
    @Test public void acceptsModuleEditorInfoCopyButRejectsAnotherField() {
        EditorInfo moduleInfo = new EditorInfo(); moduleInfo.packageName = "com.termux";
        helper.m = moduleInfo;
        copy("copied info", false); open(); assertNotNull(rbg.latest);
        ime.info.fieldId = 99; rbg.latest.views.get(0).performClick();
        assertTrue(ime.inserted.isEmpty());
    }
    public static class ThemeModule {
        final Context context;
        ThemeModule(Context context) { this.context = context; }
        public Context a() { return context; }
    }
    @Test public void nativeChipUsesTheActiveKeyboardThemeContext() {
        Context themed = new android.view.ContextThemeWrapper(ime, android.R.style.Theme_Material);
        helper.l = new ThemeModule(themed);
        copy("theme", false); open();
        assertSame(themed, rbg.latest.views.get(0).getContext());
    }
    @Test public void ordinaryEditorsKeepStockPathAndConnection() {
        copy("ordinary", false); ime.info.packageName = "ordinary.editor";
        InputConnection original = ime.connection;
        assertFalse(TermuxClipboardSuggestion.handle(helper));
        TermuxClipboardSuggestion.start(ime); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(rbg.latest); assertSame(original, ime.connection);
        assertFalse(TermuxClipboardSuggestion.handle(new Object()));
    }
    @Test public void multilineTapNeverCommitsWithoutConfirmationWindow() {
        copy("echo one\necho two\n", false); open();
        rbg.latest.views.get(0).performClick();
        assertTrue(ime.inserted.isEmpty()); // Detached chip cannot open an attached confirmation.
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog == null || !dialog.isShowing());
    }
    @Test public void multilineRequiresSeparateConfirmationAndCommitsExactlyOnce() {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        rbg.host = new android.widget.FrameLayout(activity); activity.setContentView(rbg.host);
        copy("echo one\necho two\n", false); open();
        View view = rbg.latest.views.get(0); view.performClick(); view.performClick();
        assertTrue(ime.inserted.isEmpty());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog); assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(List.of("echo one\necho two\n"), ime.inserted);
        activity.finish();
    }
    @Test public void changedClipboardCancelsPendingMultilineConfirmation() {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        rbg.host = new android.widget.FrameLayout(activity); activity.setContentView(rbg.host);
        copy("first\nsecond", false); open(); rbg.latest.views.get(0).performClick();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        copy("new", false); TermuxClipboardSuggestion.handle(helper);
        assertFalse(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(ime.inserted.isEmpty());
        rbg.latest.views.get(0).performClick(); assertEquals(List.of("new"), ime.inserted);
        activity.finish();
    }
    @Test public void deferredRequestIsRetriedAfterActualHeaderInitialization() {
        copy("deferred", false); open();
        View requested = rbg.latest.views.get(0);
        assertNull(requested.getParent()); assertEquals(1, rbg.requests);
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        rbg.host = new android.widget.FrameLayout(activity); activity.setContentView(rbg.host);
        TermuxClipboardSuggestion.headerPrepared(rbg.host, qgi.a);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(requested, rbg.host.getChildAt(0));
        rbg.host.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        rbg.host.layout(0, 0, 400, 100);
        rbg.host.getViewTreeObserver().dispatchOnGlobalLayout();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        int attempts = rbg.requests;
        TermuxClipboardSuggestion.handle(helper);
        assertEquals(attempts, rbg.requests);
        requested.performClick(); assertEquals(List.of("deferred"), ime.inserted);
        activity.finish();
    }
    @Test public void attachedButFullyClippedChipIsNotConsideredVisible() throws Exception {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().visible().get();
        rbg.host = new android.widget.FrameLayout(activity); activity.setContentView(rbg.host);
        copy("clipped", false); open();
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 400, 800);
        View requested = rbg.latest.views.get(0);
        // Robolectric does not drive the test IME window's visibility via WindowManager.
        // Set the host attachment's window flag explicitly for these geometry assertions.
        Object attachment = org.robolectric.util.ReflectionHelpers.getField(requested, "mAttachInfo");
        org.robolectric.util.ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
        rbg.host.layout(0, 0, 400, 0); requested.layout(0, 0, 100, 48);
        assertTrue(requested.isAttachedToWindow()); assertTrue(requested.isShown());
        java.lang.reflect.Method visible = TermuxClipboardSuggestion.class.getDeclaredMethod("actuallyVisible");
        visible.setAccessible(true); assertEquals(false, visible.invoke(null));
        rbg.host.layout(0, 0, 400, 100); requested.layout(0, 0, 100, 48);
        assertEquals(true, visible.invoke(null));
        rbg.host.setAlpha(0f); assertEquals(false, visible.invoke(null));
        activity.finish();
    }
    @Test public void permanentlyUnavailableHolderHasBoundedRetriesAndStopsAtSessionEnd() {
        android.app.Activity activity = Robolectric.buildActivity(android.app.Activity.class).setup().get();
        rbg.host = new android.widget.FrameLayout(activity); activity.setContentView(rbg.host);
        rbg.defer = true;
        copy("never log this text", false); open();
        TermuxClipboardSuggestion.headerPrepared(rbg.host, qgi.a);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        for (int i = 0; i < 10; i++) {
            rbg.host.getViewTreeObserver().dispatchOnGlobalLayout();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(3, rbg.requests);
        assertNull(rbg.latest.views.get(0).getParent());
        TermuxClipboardSuggestion.suspend();
        rbg.host.getViewTreeObserver().dispatchOnGlobalLayout();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(3, rbg.requests); assertTrue(ime.inserted.isEmpty());
        for (org.robolectric.shadows.ShadowLog.LogItem log : org.robolectric.shadows.ShadowLog.getLogsForTag("GboardTermuxClip")) {
            assertFalse(log.msg.contains("never log this text"));
        }
        activity.finish();
    }
    @Test public void privacyChangeAfterRenderPreventsInsertion() {
        copy("visible", false); open(); View old = rbg.latest.views.get(0);
        ime.info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        old.performClick(); assertTrue(ime.inserted.isEmpty());
        ime.info.imeOptions = 0; ime.connection = null;
        old.performClick(); assertTrue(ime.inserted.isEmpty());
    }
}

enum qgi { HEADER; static final qgi a = HEADER; }
enum rbl { c }
class odi {
    static boolean disabled;
    public static boolean x(String prefix, String option, EditorInfo info) { return disabled; }
}
class rjb {
    static boolean unlocked = true;
    public static boolean d() { return unlocked; }
}
class rbk {
    final List<View> views;
    rbk(List<View> views) { this.views = views; }
}
class rbj {
    private List<View> views;
    public void b(rbl category) { }
    public void d(String source) { }
    public void e(List<View> value) { views = value; }
    public rbk a() { return new rbk(views); }
}
class rbg {
    static rbk latest;
    static android.widget.FrameLayout host;
    static int requests;
    static boolean defer;
    public static void a(rbk value, pvy priority) {
        throw new AssertionError("Single-suggestion overload must not be used for Termux");
    }
    public static void c(java.util.Map<qgi, rbk> bySurface, pvy priority) {
        assertEquals(1, bySurface.size()); assertTrue(bySurface.containsKey(qgi.a));
        latest = bySurface.get(qgi.a); requests++;
        if (host != null && !defer) { host.removeAllViews(); host.addView(latest.views.get(0)); }
    }
}
class rbf {
    static int clears;
    public static void c(rbl category, boolean force) { clears++; }
}
