package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.text.InputType;
import android.util.Log;
import android.view.inputmethod.EditorInfo;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Live editor identity for Rambler dictation.
 *
 * <p>{@code AgenticDictationExtension.onActivateInternal(EditorInfo)} is not re-run when the
 * user switches apps while the extension stays active, so the EditorInfo it received can belong
 * to a previous app (observed: ChatGPT dictation attributed to com.termux). The authoritative
 * source is the InputMethodService itself: {@code onStartInputView} (hooked on the reviewed
 * 18.8.3 owner, the same target used by Clipboard search and Manual incognito) records the
 * service, and {@link InputMethodService#getCurrentInputEditorInfo()} is read live whenever an
 * identity is needed. The extension's own EditorInfo is only a last-resort fallback.</p>
 *
 * <p>Only identity metadata (package, field id, input class/variation, action) is kept or
 * logged. No dictated text.</p>
 */
public final class RamblerEditorSession {
    static final String TAG = "RamblerSession";

    /** Immutable snapshot of the fields that identify one editor. */
    static final class Identity {
        final String packageName;
        final int fieldId;
        final int inputType;
        final int imeOptions;
        final String fieldName;
        final String privateImeOptions;
        final int initialSelStart;
        final int initialSelEnd;
        final EditorInfo info;

        private Identity(EditorInfo info) {
            this.info = info;
            this.packageName = info.packageName;
            this.fieldId = info.fieldId;
            this.inputType = info.inputType;
            this.imeOptions = info.imeOptions;
            this.fieldName = info.fieldName;
            this.privateImeOptions = info.privateImeOptions;
            this.initialSelStart = info.initialSelStart;
            this.initialSelEnd = info.initialSelEnd;
        }

        static Identity of(EditorInfo info) {
            return info == null ? null : new Identity(info);
        }

        /** A Gboard RELOAD of the same field recreates EditorInfo; flags may churn, identity not. */
        boolean sameEditor(Identity other) {
            if (other == null) return false;
            if (other == this || other.info == info) return true;
            if (!Objects.equals(packageName, other.packageName)) return false;
            int mask = InputType.TYPE_MASK_CLASS | InputType.TYPE_MASK_VARIATION;
            return fieldId == other.fieldId
                    && (inputType & mask) == (other.inputType & mask)
                    && (imeOptions & EditorInfo.IME_MASK_ACTION) == (other.imeOptions & EditorInfo.IME_MASK_ACTION)
                    && Objects.equals(fieldName, other.fieldName);
        }

        /** Metadata only: never text. */
        String describe() {
            return (packageName == null ? "<null>" : packageName) + "#" + fieldId
                    + " type=0x" + Integer.toHexString(inputType)
                    + " action=" + (imeOptions & EditorInfo.IME_MASK_ACTION);
        }
    }

    private static final AtomicLong START_INPUT_SEQ = new AtomicLong(0L);
    private static volatile WeakReference<InputMethodService> service = new WeakReference<>(null);
    private static volatile Identity lastStarted;
    private static volatile Identity lastActivated;
    private static volatile boolean buildLogged;

    private RamblerEditorSession() {
    }

    /** Hook: exit of InputMethodService.onStartInputView(EditorInfo, boolean). */
    public static void onInputViewStarted(Object receiver) {
        try {
            if (!buildLogged) {
                buildLogged = true;
                try {
                    Log.i("GboardPatchesBuild", "build=" + RamblerDynamicConfig.BUILD_VERSION);
                } catch (Throwable ignored) {
                    // Logging must never break the IME.
                }
            }
            if (receiver instanceof InputMethodService ims) {
                START_INPUT_SEQ.incrementAndGet();
                service = new WeakReference<>(ims);
                lastStarted = Identity.of(ims.getCurrentInputEditorInfo());
                if (lastStarted != null) {
                    RamblerEnhancementsSettings.activePackage = lastStarted.packageName;
                    RamblerTextPipeline.onEditorReturned(ims, lastStarted);
                }
                RamblerRecoveryRuntime.onInputViewStarted(ims, lastStarted);
            }
        } catch (Throwable throwable) {
            log("onInputViewStarted failed: " + throwable.getClass().getSimpleName());
        }
    }

    /** Fallback source only: the extension's EditorInfo can be stale after app switches. */
    static void onExtensionActivate(EditorInfo info) {
        lastActivated = Identity.of(info);
    }

    /** Best live identity of the focused editor: service, then onStartInputView, then extension. */
    static Identity current() {
        InputMethodService ims = service.get();
        if (ims != null) {
            try {
                Identity live = Identity.of(ims.getCurrentInputEditorInfo());
                if (live != null && live.packageName != null) return live;
            } catch (Throwable ignored) {
                // Fall through to snapshots.
            }
        }
        Identity started = lastStarted;
        return started != null ? started : lastActivated;
    }

    static InputMethodService currentService() {
        return service.get();
    }

    public static long currentStartInputSeq() {
        return START_INPUT_SEQ.get();
    }

    public static boolean isSensitiveOrIncognito(EditorInfo editorInfo, Context context) {
        if (RamblerTextPipeline.isSensitiveOrIncognitoField(editorInfo)) {
            return true;
        }
        try {
            if (dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime
                    .isManualIncognitoActive()) {
                return true;
            }
        } catch (Throwable ignored) {
            // Optional module.
        }
        return false;
    }

    static boolean matchesContinuity(Identity origin, EditorInfo currentInfo) {
        if (origin == null || currentInfo == null) {
            return false;
        }
        Identity current = Identity.of(currentInfo);
        if (current == null || !origin.sameEditor(current)) {
            return false;
        }
        return Objects.equals(origin.privateImeOptions, current.privateImeOptions);
    }

    public static String currentPackage() {
        Identity id = current();
        return id == null ? null : id.packageName;
    }

    static void log(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
            // Never propagate logging errors.
        }
    }

    // Test seams.
    static void resetForTesting() {
        START_INPUT_SEQ.set(0L);
        service = new WeakReference<>(null);
        lastStarted = null;
        lastActivated = null;
    }

    static void setStartedForTesting(EditorInfo info) {
        START_INPUT_SEQ.incrementAndGet();
        lastStarted = Identity.of(info);
    }

    static void setServiceForTesting(InputMethodService ims) {
        service = new WeakReference<>(ims);
    }

    static long bumpStartInputSeqForTesting() {
        return START_INPUT_SEQ.incrementAndGet();
    }
}
