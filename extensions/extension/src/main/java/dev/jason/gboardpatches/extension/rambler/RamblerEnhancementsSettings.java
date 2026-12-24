package dev.jason.gboardpatches.extension.rambler;

import android.content.Context;
import android.content.SharedPreferences;
import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;

final class RamblerEnhancementsSettings {
    static volatile String activePackage;
    static Context context() { return GboardFlagRuntimeContext.resolveContext(); }
    static SharedPreferences preferencesOrNull(Context c) { return GboardFlagRuntimeContext.preferencesOrNull(c); }
    static String key(String name) { return "pref_rambler_tools_" + name; }
    static boolean enabled(String name, boolean fallback) {
        SharedPreferences p = preferencesOrNull(context());
        return p == null ? fallback : p.getBoolean(key(name), fallback);
    }
    static String value(String name) {
        SharedPreferences p = preferencesOrNull(context());
        return p == null ? "" : p.getString(key(name), "");
    }
    static long number(String name, long fallback) {
        try { return Math.max(0, Long.parseLong(value(name))); }
        catch (NumberFormatException ignored) { return fallback; }
    }
    static boolean allowed(String name, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        for (String item : value(name).split("[,;\\s]+")) if (pkg.equals(item)) return true;
        return false;
    }
    static String readVoiceSendTriggers(Context c) { return value("sendWords"); }
    static String readVoiceSearchTriggers(Context c) { return value("searchWords"); }
    static boolean readStripTrailingPeriod(Context c) { return enabled("period", false); }
    static boolean readSearchStripTrailingPeriod(Context c) { return enabled("smart", true); }
    static boolean readWritingToolsSavedPromptsBarEnabled(Context c) { return enabled("prompts", true); }
    static boolean readStatsEnabled(Context c) { return enabled("stats", true); }
    static int clampTypingBaselineWpm(int v) { return Math.max(1, v); }

    /** "cursor" (default), "append" or "native". Legacy booleans are honoured when unset. */
    static String mode() {
        String m = value("mode");
        if (!m.isEmpty()) return m;
        if (enabled("append", false)) return "append";
        return enabled("cursor", true) ? "cursor" : "native";
    }

    static Object override(String name, Object raw) {
        if (raw instanceof Long) {
            if ("jetson_surrounding_text_length_limit".equals(name) && "append".equals(mode())) return 0L;
            if ("jetson_max_session_duration_seconds".equals(name)) {
                long minutes = number("minutes", 0);
                if (minutes > 0 && minutes <= Long.MAX_VALUE / 60) return minutes * 60;
            }
            if ("agentic_dictation_deactivation_delay_ms".equals(name)) {
                long current = ((Long) raw).longValue();
                return current < GboardRamblerStockPolicy.MIN_DEACTIVATION_DELAY_MS
                        ? Long.valueOf(GboardRamblerStockPolicy.MIN_DEACTIVATION_DELAY_MS)
                        : raw;
            }
        }
        if (!(raw instanceof Boolean)) return raw;
        switch (name) {
            case "agentic_dictation_enable_auto_parallel_retry":
            case "enable_pcm_audio_caching_for_offline_fallback":
            case "jetson_defer_error_propagation_on_network_failure":
                return enabled("retry", true) ? Boolean.TRUE : raw;
            case "agentic_dictation_ignore_start_of_speech":
                return (enabled("retry", true) && RamblerCaptureMonitor.shouldIgnoreSosForCurrentSession())
                        ? Boolean.TRUE : raw;
            case "agentic_dictation_cancel_dictation_on_voice_unavailable_field":
                return (enabled("retry", true) && RamblerCaptureMonitor.isActive())
                        ? Boolean.FALSE : raw;
            case "jetson_enable_cursor_awareness": return "cursor".equals(mode());
            case "jetson_send_only_selected_text_if_present": return !"native".equals(mode());
            case "enable_rambler_al_toolbar_overflow_menu": return enabled("overflow", false) ? Boolean.TRUE : raw;
            case "rambler_preserve_rewritten_text_on_revert": return enabled("preserve", false) ? Boolean.TRUE : raw;
            case "jetson_reselect_after_edit": return enabled("reselect", false);
            case "agentic_dictation_enable_app_info_context":
                return enabled("context", false) && activePackage != null && !allowed("exclude", activePackage);
            default: return raw;
        }
    }
}
