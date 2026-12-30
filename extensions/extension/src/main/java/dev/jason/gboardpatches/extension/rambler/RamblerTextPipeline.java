// Adapted from assc0d3r/GLYPHCHEMY bd812fc (dev.abotmaker.ramblerenhancements).
package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.Log;
import android.view.inputmethod.EditorInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Post-dictation productivity pipeline for Gboard Rambler:
 * <ol>
 *   <li>Hands-Free Voice Send &amp; Search Suffixes (opt-in, strictly gated on the active field's
 *       {@link EditorInfo#imeOptions} action).</li>
 *   <li>Deterministic Voice Snippets (spoken trigger &rarr; exact literal expansion).</li>
 *   <li>Post-Dictation Find &amp; Replace (plain text or regex, optional case-sensitive and
 *       per-app scope) + global/per-app Strip Trailing Period.</li>
 *   <li>Local Dictation History (on-device 50-entry ring buffer).</li>
 * </ol>
 *
 * <p>Each dictation is bound to the editor focused when it starts, resolved live from the
 * InputMethodService lifecycle by {@link RamblerEditorSession}; per-app behaviour (instructions,
 * App context, Send/Search, Strip trailing period, history attribution) uses that identity.</p>
 */
public final class RamblerTextPipeline {
    private static final String TAG = "RamblerEnhancements";
    public static final String PREF_KEY_SNIPPETS_JSON = "pref_rambler_snippets_v1";
    public static final String PREF_KEY_REPLACE_RULES_JSON = "pref_rambler_replace_rules_v1";


    // Preserves abbreviations like "e.g.", "i.e.", "U.S.", "a.m.", "Mr.", "Dr.", "vs.", "etc."
    private static final Pattern DOTTED_ABBREVIATION =
            Pattern.compile("(?i)(?:^|[\\s(\\[\"'])(?:(?:[a-z]\\.){2,}|(?:mr|mrs|ms|dr|prof|jr|sr|st|vs|etc|fig|no)\\.)$");

    public static final class SnippetRule {
        public final String id;
        public final String trigger;
        public final String expansion;
        public final boolean enabled;

        public SnippetRule(String id, String trigger, String expansion, boolean enabled) {
            this.id = (id == null || id.trim().isEmpty())
                    ? "snip_" + System.currentTimeMillis()
                    : id.trim();
            this.trigger = trigger == null ? "" : trigger.trim();
            this.expansion = expansion == null ? "" : expansion;
            this.enabled = enabled;
        }
    }

    public static final class ReplaceRule {
        public final String id;
        public final String find;
        public final String replace;
        public final boolean regex;
        public final boolean caseSensitive;
        public final List<String> packages;
        public final boolean enabled;

        public ReplaceRule(
                String id,
                String find,
                String replace,
                boolean regex,
                boolean caseSensitive,
                Collection<String> packages,
                boolean enabled) {
            this.id = (id == null || id.trim().isEmpty())
                    ? "rep_" + System.currentTimeMillis()
                    : id.trim();
            this.find = find == null ? "" : find;
            this.replace = replace == null ? "" : replace;
            this.regex = false;
            this.caseSensitive = caseSensitive;
            LinkedHashSet<String> cleaned = new LinkedHashSet<String>();
            if (packages != null) {
                for (String pkg : packages) {
                    if (pkg != null && !pkg.trim().isEmpty()) {
                        cleaned.add(pkg.trim());
                    }
                }
            }
            this.packages = Collections.unmodifiableList(new ArrayList<String>(cleaned));
            this.enabled = enabled;
        }

        public boolean appliesToPackage(String packageName) {
            if (packages.isEmpty()) {
                return true;
            }
            if (packageName == null || packageName.trim().isEmpty()) {
                return false;
            }
            return packages.contains(packageName.trim());
        }
    }

    public static final class ProcessedCommit {
        public final String text;
        public final int imeActionToTrigger; // 0 = none, IME_ACTION_SEND (4), IME_ACTION_SEARCH (3)

        public ProcessedCommit(String text, int imeActionToTrigger) {
            this.text = text == null ? "" : text;
            this.imeActionToTrigger = imeActionToTrigger;
        }
    }

    private static volatile Class<?> cachedPcnClass;
    private static volatile Method cachedPcnEditorInfoMethod;
    private static volatile Method cachedPcnPerformActionMethod;

    /**
     * Fallback identity only. onActivateInternal does not re-run when the user switches apps
     * while the extension stays active, so this EditorInfo may belong to a previous app; the
     * live identity comes from {@link RamblerEditorSession} (InputMethodService lifecycle).
     */
    public static void onExtensionActivate(Object agenticExtension, EditorInfo editorInfo) {
        try {
            RamblerEditorSession.onExtensionActivate(editorInfo);
            RamblerCacheProbe.onActivate(agenticExtension);
            RamblerNativeMic.onExtension(agenticExtension);
            String pkg = RamblerEditorSession.currentPackage();
            RamblerEnhancementsSettings.activePackage = pkg != null ? pkg
                    : editorInfo == null ? null : editorInfo.packageName;
        } catch (Throwable throwable) {
            logWarningSafely("onExtensionActivate hook failed", throwable);
        }
    }

    static final String REJECT_CANCELLED = "cancelled";
    static final String REJECT_EDITOR_CHANGED = "editor-changed";

    /** Editor that was focused when this dictation started (never the extension's stale copy). */
    private static volatile RamblerEditorSession.Identity session;
    /** Effective cancellation only: native abortVoiceSession (ABORT_COMPOSING). */
    private static volatile boolean cancelled;
    /** Explicit user cancel (e.g. close button X), distinct from transient RELOAD/deactivate. */
    private static volatile boolean userCancelled;
    /** Normal end of recognition. The final result may still arrive and must be committed. */
    private static volatile boolean recognitionStopped;
    private static volatile ProcessedCommit pending;
    private static volatile boolean historySaved;
    private static volatile long generation;
    private static volatile long notifiedGeneration = -1;

    private static final long LATE_TRANSCRIPT_TTL_MS = 60_000L;
    private static volatile RamblerEditorSession.Identity lateSession;
    private static volatile String lateText;
    private static volatile long lateTimestampMs;

    enum AbortReason {
        USER_EXPLICIT_CANCEL,
        TRANSIENT_RELOAD_UNAVAILABLE,
        SYSTEM_DEACTIVATE,
        NO_SPEECH_DETECTED
    }

    static AbortReason classifyAbort(String via) {
        if (via == null) return AbortReason.USER_EXPLICIT_CANCEL;
        if (via.contains("fnm.j")) return AbortReason.TRANSIENT_RELOAD_UNAVAILABLE;
        if (via.contains("fiu.z")) return AbortReason.SYSTEM_DEACTIVATE;
        if (via.contains("feu.") || via.contains("fmf.")) return AbortReason.NO_SPEECH_DETECTED;
        return AbortReason.USER_EXPLICIT_CANCEL;
    }

    public static void onVoiceStart() {
        generation++;
        session = RamblerEditorSession.current();
        cancelled = false;
        userCancelled = false;
        recognitionStopped = false;
        pending = null;
        lateSession = null;
        lateText = null;
        lateTimestampMs = 0L;
        historySaved = false;
        RamblerEditorSession.Identity id = session;
        if (id != null) RamblerEnhancementsSettings.activePackage = id.packageName;
        RamblerEditorSession.log("voice start gen=" + generation + " editor="
                + (id == null ? "<unknown>" : id.describe()));
        RamblerDictationStats.onVoiceStart();
        RamblerDurationNotice.onSessionStart(generation);
        RamblerCaptureMonitor.onSessionStart(generation);
        RamblerRecoveryRuntime.onVoiceStart(generation, id);
    }

    /** Hook: onVoiceStop. Recognition ended normally; this is NOT a cancellation. */
    public static void onVoiceStop() {
        recognitionStopped = true;
        RamblerDurationNotice.onSessionEnd();
        RamblerEditorSession.log("voice stop gen=" + generation + " (final result still accepted) "
                + RamblerCaptureMonitor.summary());
        RamblerCaptureMonitor.onSessionEnd();
    }

    /** Hook: onVoiceError. Logged only: native retry/cache may still deliver a final result. */
    public static void onVoiceError() {
        RamblerDurationNotice.onSessionEnd();
        RamblerEditorSession.log("voice error gen=" + generation + " stopped=" + recognitionStopped
                + " " + RamblerCaptureMonitor.summary());
    }

    /** Hook: abortVoiceSession. Classifies system vs explicit user cancel. */
    public static void cancel() {
        boolean wasActive = RamblerCaptureMonitor.isActive();
        boolean hadSpeech = RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession();
        String via = callerSummary();
        AbortReason reason = RamblerRecoveryRuntime.isExplicitUserCancel(generation)
                ? AbortReason.USER_EXPLICIT_CANCEL
                : classifyAbort(via);
        String silenceMsg = (wasActive && reason == AbortReason.NO_SPEECH_DETECTED)
                ? RamblerCaptureMonitor.actionableSilenceMessage() : null;
        String captureSummary = RamblerCaptureMonitor.summary();
        cancelled = true;
        if (reason == AbortReason.USER_EXPLICIT_CANCEL || !hadSpeech) {
            if (reason == AbortReason.USER_EXPLICIT_CANCEL) {
                userCancelled = true;
                lateSession = null;
                lateText = null;
                lateTimestampMs = 0L;
            }
        }
        pending = null;
        generation++;
        RamblerDurationNotice.onSessionEnd();
        RamblerCaptureMonitor.onSessionEnd();
        RamblerEditorSession.log("voice abort gen=" + generation + " active=" + wasActive
                + " abortReason=" + reason.name() + " userCancelled=" + userCancelled
                + " hasAudio=" + RamblerCacheProbe.hasBufferedAudio()
                + " " + captureSummary + " via=" + via);
        if (silenceMsg != null) {
            showToastSafe(silenceMsg);
        }
    }

    private static void showToastSafe(String message) {
        try {
            android.content.Context ctx = dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext
                    .resolveContext();
            if (ctx == null) return;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                try {
                    android.widget.Toast.makeText(ctx, message, android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * Phase 0 diagnostic: which native path aborted the session (class.method of the first frames
     * outside this runtime; obfuscated names, no arguments, no text).
     */
    private static String callerSummary() {
        try {
            StackTraceElement[] frames = new Throwable().getStackTrace();
            StringBuilder out = new StringBuilder();
            int taken = 0;
            for (StackTraceElement frame : frames) {
                String cls = frame.getClassName();
                if (cls.startsWith("dev.jason.gboardpatches")) continue;
                if (taken > 0) out.append('<');
                out.append(cls.substring(cls.lastIndexOf('.') + 1)).append('.').append(frame.getMethodName());
                if (++taken == 4) break;
            }
            return out.toString();
        } catch (Throwable ignored) {
            return "?";
        }
    }

    /**
     * Phase 0 hook: entry of AgenticDictationExtension.onVoiceText (a transcript arrived). Tells
     * whether a result still reaches the extension after an abort or a stop; metadata only.
     */
    public static void onVoiceText() {
        try {
            RamblerEditorSession.log("voice text gen=" + generation + " cancelled=" + cancelled
                    + " userCancelled=" + userCancelled
                    + " stopped=" + recognitionStopped + " " + RamblerCaptureMonitor.summary());
        } catch (Throwable ignored) {
            // Diagnostics only.
        }
    }

    /**
     * Hook invoked on the inactive-extension branch of {@code Lfiu;->j(Labhx;Lsmg;Ljava/lang/String;)V}
     * right before native {@code "Extension is not activated, skipping onVoiceText"} returns.
     * Preserves finalized transcripts for the same editor when the session was not explicitly
     * cancelled by the user. Never logs user text.
     */
    public static void onInactiveVoiceText(Object extension, Object voiceTextProto) {
        try {
            if (userCancelled) {
                RamblerEditorSession.log("lateDelivery=skipped reason=user-cancelled gen=" + generation);
                return;
            }
            String finalized = extractFinalVoiceText(voiceTextProto);
            if (finalized == null || finalized.trim().isEmpty()) {
                return;
            }
            RamblerEditorSession.Identity start = session;
            if (start == null) {
                RamblerEditorSession.log("lateDelivery=skipped reason=no-session gen=" + generation);
                return;
            }
            Context ctx = RamblerEnhancementsSettings.context();
            if (ctx != null && start.info != null && !isSensitiveOrIncognitoField(start.info)
                    && RamblerEnhancementsSettings.enabled("history", true)
                    && !dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime
                            .isManualIncognitoActive()
                    && !historySaved) {
                VoiceHistory.add(ctx, start.packageName, finalized);
                historySaved = true;
            }
            RamblerEditorSession.Identity current = RamblerEditorSession.current();
            boolean same = current != null && start.sameEditor(current);
            android.inputmethodservice.InputMethodService ims = RamblerEditorSession.currentService();
            if (same && ims != null) {
                android.view.inputmethod.InputConnection ic = ims.getCurrentInputConnection();
                if (ic != null) {
                    String toCommit = transformForLateCommit(ctx, finalized, start);
                    if (ic.commitText(toCommit, 1)) {
                        RamblerEditorSession.log("lateDelivery=immediate sameEditor=true gen=" + generation);
                        return;
                    }
                }
            }
            lateSession = start;
            lateText = finalized;
            lateTimestampMs = android.os.SystemClock.elapsedRealtime();
            RamblerEditorSession.log("lateDelivery=queued sameEditor=" + same + " gen=" + generation);
        } catch (Throwable ignored) {
        }
    }

    /** Called from {@link RamblerEditorSession#onInputViewStarted(Object)} when an editor connects. */
    static void onEditorReturned(
            android.inputmethodservice.InputMethodService ims,
            RamblerEditorSession.Identity returnedEditor) {
        String text = lateText;
        RamblerEditorSession.Identity target = lateSession;
        long ts = lateTimestampMs;
        if (text == null || target == null || returnedEditor == null || ims == null) {
            return;
        }
        long age = android.os.SystemClock.elapsedRealtime() - ts;
        if (age < 0 || age > LATE_TRANSCRIPT_TTL_MS || userCancelled) {
            lateSession = null;
            lateText = null;
            lateTimestampMs = 0L;
            return;
        }
        if (!target.sameEditor(returnedEditor)) {
            RamblerEditorSession.log("lateDelivery=blocked reason=editor-changed");
            return;
        }
        lateSession = null;
        lateText = null;
        lateTimestampMs = 0L;
        try {
            android.view.inputmethod.InputConnection ic = ims.getCurrentInputConnection();
            if (ic != null) {
                String toCommit = transformForLateCommit(RamblerEnhancementsSettings.context(), text, target);
                boolean ok = ic.commitText(toCommit, 1);
                RamblerEditorSession.log("lateDelivery=on-return sameEditor=true ok=" + ok + " ageMs=" + age);
                if (ok) {
                    showToastSafe("Ditado recuperado no mesmo campo.");
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String transformForLateCommit(
            Context ctx, String rawText, RamblerEditorSession.Identity id) {
        if (ctx == null || id == null || id.info == null || isSensitiveOrIncognitoField(id.info)) {
            return rawText;
        }
        try {
            ProcessedCommit processed = transformText(ctx, rawText, id.info, id.packageName);
            return processed.text.trim().isEmpty() ? rawText : processed.text;
        } catch (Throwable ignored) {
            return rawText;
        }
    }

    /** Extracts finalized text from {@code Labhx} (field {@code b}: list of {@code Labib} with {@code c}=text, {@code d}=isFinal). */
    static String extractFinalVoiceText(Object voiceTextProto) {
        if (voiceTextProto == null) return null;
        try {
            java.lang.reflect.Field listField = voiceTextProto.getClass().getField("b");
            Object listObj = listField.get(voiceTextProto);
            if (!(listObj instanceof java.util.List<?> spans) || spans.isEmpty()) {
                return null;
            }
            StringBuilder out = new StringBuilder();
            for (Object span : spans) {
                if (span == null) continue;
                java.lang.reflect.Field finalField = span.getClass().getField("d");
                boolean isFinal = finalField.getBoolean(span);
                if (!isFinal) continue;
                java.lang.reflect.Field textField = span.getClass().getField("c");
                Object t = textField.get(span);
                if (t instanceof String s && !s.isEmpty()) {
                    out.append(s);
                }
            }
            return out.length() > 0 ? out.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Hook wrapping the direct-append commit. Rejects only an effective cancellation or a commit
     * aimed at a different editor than the one the dictation started in. When the identity cannot
     * be established at all, Gboard's stock behaviour (commit to its current connection) is kept.
     */
    public static boolean canAppend(Object connection) {
        String reason = rejectReason(connection);
        if (reason == null) return true;
        RamblerEditorSession.log("append rejected gen=" + generation + " reason=" + reason);
        if (!reason.startsWith(REJECT_CANCELLED)) notifyNotInserted(reason);
        return false;
    }

    static String rejectReason(Object connection) {
        if (cancelled) return REJECT_CANCELLED;
        RamblerEditorSession.Identity start = session;
        if (start == null) return null;
        RamblerEditorSession.Identity target = RamblerEditorSession.Identity.of(resolveEditorInfo(connection));
        String source = "connection";
        if (target == null) {
            target = RamblerEditorSession.current();
            source = "service";
        }
        if (target == null) return null;
        if (!start.sameEditor(target)) {
            return REJECT_EDITOR_CHANGED + "(" + source + ": " + start.describe() + " -> " + target.describe() + ")";
        }
        return null;
    }

    public static String processCommitText(Object pcn, String rawText) {
        pending = null;
        if (rawText == null) return null;
        try {
            Context ctx = RamblerEnhancementsSettings.context();
            RamblerEditorSession.Identity id = session;
            if (id == null) id = RamblerEditorSession.current();
            EditorInfo info = id == null ? null : id.info;
            if (ctx == null || info == null || isSensitiveOrIncognitoField(info)) return rawText;
            if (RamblerEnhancementsSettings.enabled("history", true)
                    && !dev.jason.gboardpatches.extension.manualincognito.GboardManualIncognitoRuntime
                            .isManualIncognitoActive()) {
                VoiceHistory.add(ctx, id.packageName, rawText);
                historySaved = true;
            }
            if (rejectReason(pcn) != null) return rawText; // canAppend reports it once.
            ProcessedCommit result = transformText(ctx, rawText, info, id.packageName);
            if (result.text.trim().isEmpty()) return rawText;
            pending = result;
            return result.text;
        } catch (Throwable ignored) { return rawText; }
    }

    public static void afterAppend(Object connection, boolean success) {
        ProcessedCommit result = pending;
        pending = null;
        RamblerEditorSession.log("commit gen=" + generation + " success=" + success
                + " processed=" + (result != null));
        if (!success) {
            notifyNotInserted("commit-failed");
            return;
        }
        RamblerRecoveryRuntime.onNormalCommit(generation);
        if (result == null || rejectReason(connection) != null) return;
        Context ctx = RamblerEnhancementsSettings.context();
        long token = generation;
        int action = result.imeActionToTrigger;
        RamblerEditorSession.Identity id = session;
        EditorInfo info = id == null ? null : id.info;
        if (action != 0) new Handler(Looper.getMainLooper()).post(() -> {
            if (token == generation && rejectReason(connection) == null
                    && (supportedDirectAction(info) == action || supportedSearchBarAction(info) == action))
                invokePerformEditorAction(connection, action);
        });
        try { RamblerDictationStats.onDictationCommitted(ctx, result.text); }
        catch (Throwable ignored) { }
    }

    /**
     * Called only after the shared, native outer endBatchEdit() has returned normally.
     * Never called from beginBatchEdit, nested batches, or exceptional cleanup.
     * No-op when direct-append already consumed pending.
     */
    public static void afterDiffCommit(Object connection) {
        try {
            if (pending == null) return;
            RamblerEditorSession.log("diff outer batch ended gen=" + generation);
            afterAppend(connection, rejectReason(connection) == null);
        } catch (Throwable failure) {
            // Optional reporting must not make a completed native endBatchEdit look
            // exceptional to the enclosing edit transaction.
            pending = null;
            RamblerEditorSession.log("diff completion reporting failed: "
                    + failure.getClass().getSimpleName());
        }
    }

    /** Explicit, once per dictation: a valid transcript never disappears silently. */
    private static void notifyNotInserted(String reason) {
        long gen = generation;
        if (notifiedGeneration == gen) return;
        notifiedGeneration = gen;
        boolean saved = historySaved;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Context ctx = RamblerEnhancementsSettings.context();
                if (ctx == null) return;
                String what = reason.startsWith(REJECT_EDITOR_CHANGED)
                        ? "o campo de texto mudou durante o ditado" : "o aplicativo recusou o texto";
                android.widget.Toast.makeText(ctx, "Ditado não inserido: " + what + "."
                        + (saved ? " O texto foi salvo no Histórico de ditado." : ""),
                        android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                // Notification must never break the IME.
            }
        });
    }

    // Test seams.
    static void resetForTesting() {
        session = null;
        cancelled = false;
        userCancelled = false;
        recognitionStopped = false;
        pending = null;
        lateSession = null;
        lateText = null;
        lateTimestampMs = 0L;
        historySaved = false;
        generation = 0;
        notifiedGeneration = -1;
        cachedPcnClass = null;
        cachedPcnEditorInfoMethod = null;
        cachedPcnPerformActionMethod = null;
    }

    static String pendingLateTextForTesting() {
        return lateText;
    }

    /** Fail-closed guard: never run processing in password or incognito fields. */
    public static boolean isSensitiveOrIncognitoField(EditorInfo editorInfo) {
        if (editorInfo == null) {
            return false;
        }
        if ((editorInfo.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) {
            return true;
        }
        int inputType = editorInfo.inputType;
        int cls = inputType & InputType.TYPE_MASK_CLASS;
        int var = inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_TEXT) {
            return var == InputType.TYPE_TEXT_VARIATION_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        if (cls == InputType.TYPE_CLASS_NUMBER) {
            return var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
        }
        return false;
    }

    public static ProcessedCommit transformText(
            Context context, String rawText, EditorInfo editorInfo, String packageName) {
        if (rawText == null || context == null) {
            return new ProcessedCommit(rawText == null ? "" : rawText, 0);
        }
        String text = rawText;
        int matchedAction = 0;

        // 1. Hands-free Voice Send / Search suffix detection (strictly gated on EditorInfo action).
        int supportedAction = supportedDirectAction(editorInfo);
        if (supportedAction == EditorInfo.IME_ACTION_SEND
                && RamblerEnhancementsSettings.allowed("Send", packageName)) {
            List<String> triggers = parseTriggerPhrases(
                    RamblerEnhancementsSettings.readVoiceSendTriggers(context));
            String stripped = stripMatchingSuffix(text, triggers);
            if (stripped != null) {
                text = stripped;
                matchedAction = EditorInfo.IME_ACTION_SEND;
            }
        } else if (supportedAction == EditorInfo.IME_ACTION_SEARCH
                && RamblerEnhancementsSettings.allowed("Search", packageName)) {
            List<String> triggers = parseTriggerPhrases(
                    RamblerEnhancementsSettings.readVoiceSearchTriggers(context));
            String stripped = stripMatchingSuffix(text, triggers);
            if (stripped != null) {
                text = stripped;
                matchedAction = EditorInfo.IME_ACTION_SEARCH;
            }
        }

        // 2. Deterministic Voice Snippets (longest trigger first, literal replacement).
        if (!text.isEmpty()) {
            text = applySnippets(text, readSnippets(context));
        }

        // 3. Post-dictation Find & Replace (plain or regex, global or per-app).
        if (!text.isEmpty()) {
            text = applyReplaceRules(text, packageName, readReplaceRules(context));
        }

        // 4. Optional Strip Trailing Period (per-app override > global toggle > search-bar auto-strip).
        if (!text.isEmpty() && shouldStripTrailingPeriod(context, editorInfo, packageName)) {
            text = stripTrailingPeriod(text);
        }

        // 5. Optional Auto-Search on commit strictly inside user-selected apps (Search bars &
        //    browser URI Go bars only; never fires on empty text or if a suffix already matched).
        if (matchedAction == 0
                && !text.trim().isEmpty()
                && RamblerEnhancementsSettings.allowed("Auto", packageName)) {
            int searchBarAction = supportedSearchBarAction(editorInfo);
            if (searchBarAction != 0) {
                matchedAction = searchBarAction;
            }
        }

        return new ProcessedCommit(text, matchedAction);
    }

    public static boolean shouldStripTrailingPeriod(Context context, String packageName) {
        return shouldStripTrailingPeriod(context, null, packageName);
    }

    public static boolean shouldStripTrailingPeriod(
            Context context, EditorInfo editorInfo, String packageName) {
        if (context == null) {
            return false;
        }
        if (packageName != null && !packageName.trim().isEmpty()) {
            RamblerCustomInstructionRules.BehaviorOverrides overrides =
                    RamblerCustomInstructionRules.resolveBehaviorOverrides(context, packageName);
            if (overrides.stripTrailingPeriod == RamblerCustomInstructionRules.OVERRIDE_ON) {
                return true;
            }
            if (overrides.stripTrailingPeriod == RamblerCustomInstructionRules.OVERRIDE_OFF) {
                return false;
            }
        }
        if (RamblerEnhancementsSettings.readStripTrailingPeriod(context)) {
            return true;
        }
        return RamblerEnhancementsSettings.readSearchStripTrailingPeriod(context)
                && isSearchBarField(editorInfo);
    }

    /**
     * Returns {@link EditorInfo#IME_ACTION_SEARCH} for Search bars, or
     * {@link EditorInfo#IME_ACTION_GO} for single-line browser address/search Omniboxes
     * ({@link InputType#TYPE_CLASS_TEXT} + {@link InputType#TYPE_TEXT_VARIATION_URI}) when the
     * field allows enter actions (no {@link EditorInfo#IME_FLAG_NO_ENTER_ACTION}).
     * Returns {@code 0} for ordinary form inputs, password/email/numeric fields, and multi-line boxes.
     */
    public static int supportedSearchBarAction(EditorInfo editorInfo) {
        if (editorInfo == null) {
            return 0;
        }
        int opts = editorInfo.imeOptions;
        if ((opts & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return 0;
        }
        int action = opts & EditorInfo.IME_MASK_ACTION;
        if (action == EditorInfo.IME_ACTION_SEARCH) {
            return EditorInfo.IME_ACTION_SEARCH;
        }
        if (action == EditorInfo.IME_ACTION_GO && isBrowserUriSearchBar(editorInfo)) {
            return EditorInfo.IME_ACTION_GO;
        }
        return 0;
    }

    /**
     * Returns {@code true} when {@code editorInfo} represents a Search bar
     * ({@link EditorInfo#IME_ACTION_SEARCH}) or a single-line browser URI/Omnibox bar
     * ({@link EditorInfo#IME_ACTION_GO} + {@link InputType#TYPE_TEXT_VARIATION_URI}).
     */
    public static boolean isSearchBarField(EditorInfo editorInfo) {
        if (editorInfo == null) {
            return false;
        }
        int action = editorInfo.imeOptions & EditorInfo.IME_MASK_ACTION;
        if (action == EditorInfo.IME_ACTION_SEARCH) {
            return true;
        }
        return action == EditorInfo.IME_ACTION_GO && isBrowserUriSearchBar(editorInfo);
    }

    private static boolean isBrowserUriSearchBar(EditorInfo editorInfo) {
        int inputType = editorInfo.inputType;
        if ((inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) {
            return false;
        }
        if ((inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0
                || (inputType & InputType.TYPE_TEXT_FLAG_IME_MULTI_LINE) != 0) {
            return false;
        }
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        return variation == InputType.TYPE_TEXT_VARIATION_URI;
    }

    /**
     * Returns {@link EditorInfo#IME_ACTION_SEND} or {@link EditorInfo#IME_ACTION_SEARCH} only when
     * the field explicitly supports that action and does NOT disable enter actions via
     * {@link EditorInfo#IME_FLAG_NO_ENTER_ACTION}. Returns {@code 0} otherwise.
     */
    public static int supportedDirectAction(EditorInfo editorInfo) {
        if (editorInfo == null) {
            return 0;
        }
        int opts = editorInfo.imeOptions;
        if ((opts & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return 0;
        }
        int action = opts & EditorInfo.IME_MASK_ACTION;
        if (action == EditorInfo.IME_ACTION_SEND || action == EditorInfo.IME_ACTION_SEARCH) {
            return action;
        }
        return 0;
    }

    public static List<String> parseTriggerPhrases(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        String[] parts = raw.split("[,\\r\\n;]+");
        for (String part : parts) {
            String normalized = part.trim().replaceAll("\\s+", " ");
            if (!normalized.isEmpty()) {
                seen.add(normalized);
            }
        }
        List<String> list = new ArrayList<String>(seen);
        Collections.sort(list, (a, b) -> Integer.compare(b.length(), a.length()));
        return list;
    }

    /**
     * If {@code text} ends with any trigger phrase (case-insensitive, with optional trailing
     * punctuation like "." or "!" and a word boundary before the trigger), returns the cleaned
     * text with the trigger and its preceding separator removed. Returns {@code null} if no
     * trigger matched.
     */
    public static String stripMatchingSuffix(String text, List<String> triggers) {
        if (text == null || text.trim().isEmpty() || triggers == null || triggers.isEmpty()) {
            return null;
        }
        for (String trigger : triggers) {
            if (trigger == null || trigger.trim().isEmpty()) {
                continue;
            }
            // Allow flexible internal whitespace inside multi-word triggers.
            String[] words = trigger.trim().split("\\s+");
            StringBuilder regex = new StringBuilder("(?i)(?:^|(?<=[\\s,;:.!?\\-\\u2014\\u3002\\uFF0C\\uFF01\\uFF1F]))");
            for (int i = 0; i < words.length; i++) {
                if (i > 0) {
                    regex.append("[\\s\\-]+");
                }
                regex.append(Pattern.quote(words[i]));
            }
            regex.append("[\\s.!?,;\\u2026\\u3002\\uFF01\\uFF1F]*$");

            Pattern pattern = Pattern.compile(regex.toString());
            Matcher matcher = pattern.matcher(text);
            if (!matcher.find()) {
                continue;
            }
            int cut = matcher.start();
            String prefix = text.substring(0, cut);
            // Strip trailing separators immediately before the spoken trigger (", hit send",
            // " - hit send", "; hit send", whitespace), while keeping sentence punctuation
            // like "Are you free? Hit send" -> "Are you free?".
            prefix = prefix.replaceAll("[\\s,;:\\-\\u2014\\uFF0C]+$", "");
            return prefix;
        }
        return null;
    }

    public static String applySnippets(String text, List<SnippetRule> rules) {
        if (text == null || text.isEmpty() || rules == null || rules.isEmpty()) {
            return text;
        }
        List<SnippetRule> active = new ArrayList<SnippetRule>();
        for (SnippetRule rule : rules) {
            if (rule != null && rule.enabled && !rule.trigger.isEmpty()) {
                active.add(rule);
            }
        }
        if (active.isEmpty()) {
            return text;
        }
        Collections.sort(active, (a, b) -> Integer.compare(b.trigger.length(), a.trigger.length()));
        String current = text;
        for (SnippetRule rule : active) {
            String trigger = rule.trigger;
            StringBuilder regex = new StringBuilder("(?iu)");
            if (Character.isLetterOrDigit(trigger.charAt(0))) {
                regex.append("(?<![\\p{L}\\p{N}_])");
            }
            String[] words = trigger.split("\\s+");
            for (int i = 0; i < words.length; i++) {
                if (i > 0) {
                    regex.append("\\s+");
                }
                regex.append(Pattern.quote(words[i]));
            }
            if (Character.isLetterOrDigit(trigger.charAt(trigger.length() - 1))) {
                regex.append("(?![\\p{L}\\p{N}_])");
            }
            try {
                Pattern pattern = Pattern.compile(regex.toString());
                current = pattern.matcher(current)
                        .replaceAll(Matcher.quoteReplacement(rule.expansion));
            } catch (Throwable ignored) {
                // Skip invalid snippet pattern safely.
            }
        }
        return current;
    }

    public static String applyReplaceRules(
            String text, String packageName, List<ReplaceRule> rules) {
        if (text == null || text.isEmpty() || rules == null || rules.isEmpty()) {
            return text;
        }
        String current = text;
        for (ReplaceRule rule : rules) {
            if (rule == null || !rule.enabled || rule.find.isEmpty()) {
                continue;
            }
            if (!rule.appliesToPackage(packageName)) {
                continue;
            }
            try {
                int flags = rule.caseSensitive ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                {
                    Pattern p = Pattern.compile(Pattern.quote(rule.find), flags);
                    current = p.matcher(current)
                            .replaceAll(Matcher.quoteReplacement(rule.replace));
                }
            } catch (Throwable ignored) {
                // Invalid regex or backreference must never crash Gboard.
            }
        }
        return current;
    }

    /**
     * Strips a single trailing sentence-ending ASCII period (".") while preserving ellipses
     * ("..."), abbreviations ("e.g.", "U.S.", "Dr.", "etc."), and any trailing whitespace outside
     * the sentence.
     */
    public static String stripTrailingPeriod(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        int end = text.length();
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        if (end <= 0 || text.charAt(end - 1) != '.') {
            return text;
        }
        // Preserve ellipses (".." or "...") and standalone "."
        if (end == 1 || text.charAt(end - 2) == '.') {
            return text;
        }
        String core = text.substring(0, end);
        if (core.matches("(?is).*(?:https?://|www[.]|[a-z0-9-]+[.][a-z]{2,})\\S*[.]$") || DOTTED_ABBREVIATION.matcher(core).find()) {
            return text;
        }
        return core.substring(0, end - 1) + text.substring(end);
    }

    // ---- Snippets persistence ----

    public static List<SnippetRule> readSnippets(Context context) {
        SharedPreferences prefs = RamblerEnhancementsSettings.preferencesOrNull(context);
        if (prefs == null) {
            return Collections.emptyList();
        }
        return parseSnippetsJson(prefs.getString(PREF_KEY_SNIPPETS_JSON, null));
    }

    public static boolean writeSnippets(Context context, List<SnippetRule> rules) {
        SharedPreferences prefs = RamblerEnhancementsSettings.preferencesOrNull(context);
        if (prefs == null) {
            return false;
        }
        return prefs.edit()
                .putString(PREF_KEY_SNIPPETS_JSON, serializeSnippetsJson(rules))
                .commit();
    }

    public static boolean upsertSnippet(Context context, SnippetRule rule) {
        if (context == null || rule == null) {
            return false;
        }
        List<SnippetRule> list = new ArrayList<SnippetRule>(readSnippets(context));
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (rule.id.equals(list.get(i).id)) {
                list.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(rule);
        }
        return writeSnippets(context, list);
    }

    public static boolean deleteSnippet(Context context, String id) {
        if (context == null || id == null) {
            return false;
        }
        List<SnippetRule> list = new ArrayList<SnippetRule>(readSnippets(context));
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (id.equals(list.get(i).id)) {
                list.remove(i);
                removed = true;
            }
        }
        return removed && writeSnippets(context, list);
    }

    static List<SnippetRule> parseSnippetsJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            JSONArray array = new JSONArray(raw);
            List<SnippetRule> out = new ArrayList<SnippetRule>(array.length());
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String id = obj.optString("id", "snip_" + i);
                String trigger = obj.optString("trigger", "");
                String expansion = obj.optString("expansion", "");
                boolean enabled = obj.optBoolean("enabled", true);
                if (!trigger.trim().isEmpty()) {
                    out.add(new SnippetRule(id, trigger, expansion, enabled));
                }
            }
            return out;
        } catch (Throwable err) {
            logWarningSafely("Failed to parse snippets JSON", err);
            return Collections.emptyList();
        }
    }

    static String serializeSnippetsJson(List<SnippetRule> rules) {
        JSONArray array = new JSONArray();
        if (rules != null) {
            for (SnippetRule rule : rules) {
                if (rule == null || rule.trigger.isEmpty()) {
                    continue;
                }
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("id", rule.id);
                    obj.put("trigger", rule.trigger);
                    obj.put("expansion", rule.expansion);
                    obj.put("enabled", rule.enabled);
                    array.put(obj);
                } catch (Throwable ignored) {
                    // Skip malformed entry.
                }
            }
        }
        return array.toString();
    }

    // ---- Find & Replace persistence ----

    public static List<ReplaceRule> readReplaceRules(Context context) {
        SharedPreferences prefs = RamblerEnhancementsSettings.preferencesOrNull(context);
        if (prefs == null) {
            return Collections.emptyList();
        }
        return parseReplaceRulesJson(prefs.getString(PREF_KEY_REPLACE_RULES_JSON, null));
    }

    public static boolean writeReplaceRules(Context context, List<ReplaceRule> rules) {
        SharedPreferences prefs = RamblerEnhancementsSettings.preferencesOrNull(context);
        if (prefs == null) {
            return false;
        }
        return prefs.edit()
                .putString(PREF_KEY_REPLACE_RULES_JSON, serializeReplaceRulesJson(rules))
                .commit();
    }

    public static boolean upsertReplaceRule(Context context, ReplaceRule rule) {
        if (context == null || rule == null) {
            return false;
        }
        List<ReplaceRule> list = new ArrayList<ReplaceRule>(readReplaceRules(context));
        boolean replaced = false;
        for (int i = 0; i < list.size(); i++) {
            if (rule.id.equals(list.get(i).id)) {
                list.set(i, rule);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            list.add(rule);
        }
        return writeReplaceRules(context, list);
    }

    public static boolean deleteReplaceRule(Context context, String id) {
        if (context == null || id == null) {
            return false;
        }
        List<ReplaceRule> list = new ArrayList<ReplaceRule>(readReplaceRules(context));
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (id.equals(list.get(i).id)) {
                list.remove(i);
                removed = true;
            }
        }
        return removed && writeReplaceRules(context, list);
    }

    static List<ReplaceRule> parseReplaceRulesJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        try {
            JSONArray array = new JSONArray(raw);
            List<ReplaceRule> out = new ArrayList<ReplaceRule>(array.length());
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String id = obj.optString("id", "rep_" + i);
                String find = obj.optString("find", "");
                String replace = obj.optString("replace", "");
                boolean regex = obj.optBoolean("regex", false);
                boolean caseSensitive = obj.optBoolean("caseSensitive", false);
                boolean enabled = obj.optBoolean("enabled", true);
                List<String> pkgs = new ArrayList<String>();
                JSONArray pkgArray = obj.optJSONArray("packages");
                if (pkgArray != null) {
                    for (int j = 0; j < pkgArray.length(); j++) {
                        String pkg = pkgArray.optString(j, "");
                        if (!pkg.trim().isEmpty()) {
                            pkgs.add(pkg.trim());
                        }
                    }
                }
                if (!find.isEmpty()) {
                    out.add(new ReplaceRule(id, find, replace, regex, caseSensitive, pkgs, enabled));
                }
            }
            return out;
        } catch (Throwable err) {
            logWarningSafely("Failed to parse replace rules JSON", err);
            return Collections.emptyList();
        }
    }

    static String serializeReplaceRulesJson(List<ReplaceRule> rules) {
        JSONArray array = new JSONArray();
        if (rules != null) {
            for (ReplaceRule rule : rules) {
                if (rule == null || rule.find.isEmpty()) {
                    continue;
                }
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("id", rule.id);
                    obj.put("find", rule.find);
                    obj.put("replace", rule.replace);
                    obj.put("regex", rule.regex);
                    obj.put("caseSensitive", rule.caseSensitive);
                    obj.put("enabled", rule.enabled);
                    if (!rule.packages.isEmpty()) {
                        JSONArray pkgArray = new JSONArray();
                        for (String pkg : rule.packages) {
                            pkgArray.put(pkg);
                        }
                        obj.put("packages", pkgArray);
                    }
                    array.put(obj);
                } catch (Throwable ignored) {
                    // Skip malformed entry.
                }
            }
        }
        return array.toString();
    }

    // ---- Local Dictation History persistence ----

    static boolean invokePerformEditorAction(Object pcn, int imeAction) {
        if (pcn == null || imeAction == 0) {
            return false;
        }
        try {
            ensurePcnMethods(pcn.getClass());
            Method perform = cachedPcnPerformActionMethod;
            if (perform == null) {
                return false;
            }
            perform.invoke(pcn, Integer.valueOf(imeAction));
            logInfoSafely("Hands-free voice action triggered: imeAction=" + imeAction);
            return true;
        } catch (Throwable err) {
            logWarningSafely("Failed to invoke performEditorAction(" + imeAction + ")", err);
            return false;
        }
    }

    private static volatile boolean loggedEditorGetter;

    /**
     * EditorInfo of the connection Gboard is committing to. The getter is resolved on the
     * patch-resolved connection interface (exact name and return type), because R8 can give
     * several zero-argument methods of the concrete class the same name, and a first-match scan
     * of the concrete class can pick an unrelated EditorInfo getter. Returns null only when the
     * connection really has no EditorInfo; callers then fall back to the live service identity.
     */
    static EditorInfo resolveEditorInfo(Object pcn) {
        if (pcn == null) return null;
        try {
            ensurePcnMethods(pcn.getClass());
            Method getter = cachedPcnEditorInfoMethod;
            if (getter != null) {
                Object res = getter.invoke(pcn);
                if (res instanceof EditorInfo) return (EditorInfo) res;
            }
        } catch (Throwable throwable) {
            logWarningSafely("Connection EditorInfo lookup failed", throwable);
        }
        return null;
    }

    private static void ensurePcnMethods(Class<?> pcnClass) {
        if (cachedPcnClass == pcnClass) return;
        String preferredGetter = RamblerDynamicConfig.PCN_GET_EDITOR_INFO_METHOD;
        Method editorGetter = null;
        String path = "none";
        Class<?> iface = findInterface(pcnClass, RamblerDynamicConfig.PCN_INTERFACE_CLASS);
        if (iface != null) {
            editorGetter = editorInfoGetter(iface.getMethods(), preferredGetter, true);
            if (editorGetter != null) path = "interface";
        }
        if (editorGetter == null) {
            editorGetter = editorInfoGetter(pcnClass.getMethods(), preferredGetter, true);
            if (editorGetter != null) path = "class-by-name";
        }
        if (editorGetter == null) {
            editorGetter = editorInfoGetter(pcnClass.getMethods(), preferredGetter, false);
            if (editorGetter != null) path = "class-scan";
        }

        Method performMethod = null;
        String preferredPerform = RamblerDynamicConfig.PCN_PERFORM_ACTION_METHOD;
        if (preferredPerform != null && !preferredPerform.isEmpty()) {
            for (Method m : pcnClass.getMethods()) {
                Class<?>[] params = m.getParameterTypes();
                if (preferredPerform.equals(m.getName()) && params.length == 1 && params[0] == int.class
                        && m.getReturnType() == void.class && !Modifier.isStatic(m.getModifiers())) {
                    m.setAccessible(true);
                    performMethod = m;
                    break;
                }
            }
        }
        cachedPcnEditorInfoMethod = editorGetter;
        cachedPcnPerformActionMethod = performMethod;
        cachedPcnClass = pcnClass;
        if (!loggedEditorGetter) {
            loggedEditorGetter = true;
            RamblerEditorSession.log("connection EditorInfo getter path=" + path
                    + " perform=" + (performMethod != null));
        }
    }

    private static Method editorInfoGetter(Method[] methods, String name, boolean byName) {
        for (Method m : methods) {
            if (Modifier.isStatic(m.getModifiers()) || m.getParameterTypes().length != 0
                    || m.getReturnType() != EditorInfo.class) continue;
            if (byName && (name == null || !name.equals(m.getName()))) continue;
            m.setAccessible(true);
            return m;
        }
        return null;
    }

    private static Class<?> findInterface(Class<?> cls, String name) {
        if (name == null || name.isEmpty()) return null;
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            for (Class<?> i : c.getInterfaces()) {
                Class<?> hit = i.getName().equals(name) ? i : findInterface(i, name);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    public static String formatDurationLabel(int seconds) {
        if (seconds <= 0) {
            return "Gboard default";
        }
        if (seconds % 60 == 0) {
            int mins = seconds / 60;
            return mins + (mins == 1 ? " minute" : " minutes");
        }
        return seconds + " seconds";
    }

    public static String formatDurationBadge(int seconds) {
        if (seconds <= 0) {
            return "Default";
        }
        if (seconds % 60 == 0) {
            return (seconds / 60) + " min";
        }
        return seconds + "s";
    }

    private static void logInfoSafely(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
            // Never propagate logging errors.
        }
    }

    private static void logWarningSafely(String message, Throwable throwable) {
        try {
            Log.w(TAG, message, throwable);
        } catch (Throwable ignored) {
            // Never propagate logging errors.
        }
    }
}
