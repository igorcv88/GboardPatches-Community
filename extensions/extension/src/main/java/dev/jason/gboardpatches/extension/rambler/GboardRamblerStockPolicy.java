package dev.jason.gboardpatches.extension.rambler;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Typed stock-route policy for Rambler in the formal release. */
public final class GboardRamblerStockPolicy {
    public static final String SHOW_RAMBLER_DICT_SETTINGS_FLAG =
            "show_rambler_dict_settings";
    public static final String FILTER_RAMBLER_CONTRIBUTED_INPUT_VIEW_SESSION_FLAG =
            "filter_rambler_contributed_input_view_session";
    public static final String ENABLE_RAMBLER_TOOLBAR_AT_CURSOR_POSITION_FLAG =
            "enable_rambler_toolbar_at_cursor_position";
    public static final String ENABLE_RAMBLER_AL_TOOLBAR_FLAG =
            "enable_rambler_al_toolbar";
    public static final String ENABLE_AGENTIC_DICTATION_FLAG =
            "enable_agentic_dictation";
    /** Switches Rambler settings to the page that holds the voice corrections list. */
    public static final String ENABLE_VOICE_CORRECTION_LIST_SETTING_FLAG =
            "enable_rambler_voice_correction_list_setting";
    /** Shows "Remember corrected words"; the switch itself stays the user's choice. */
    public static final String SHOW_PERSONAL_DICT_BIASING_TOGGLE_FLAG =
            "show_personal_dict_biasing_settings_toggle";
    public static final String SHOW_CLEAR_ALL_CORRECTED_WORDS_FLAG =
            "show_clear_all_corrected_words_settings";
    /** Import and export menu on the voice corrections list. */
    public static final String ENABLE_VOICE_CORRECTION_LIST_IMPORT_EXPORT_FLAG =
            "enable_rambler_voice_correction_list_import_export";
    /**
     * Starts the on-device user feature cache module that stores the voice corrections list.
     * The APK default is false and only remote config turns it on, so without it added words
     * are never saved.
     */
    public static final String ENABLE_USER_FEATURE_CACHE_FLAG = "enable_user_feature_cache";
    /**
     * On-device user feature cache stores (serialized proto). The voice corrections list keeps
     * its words in the MUSE_STATS store, which the APK default list does not include.
     */
    public static final String USER_FEATURE_CACHE_FEATURES_FLAG =
            "enabled_user_feature_cache_features";
    /** Processor params; the MuseStats config in it sets the voice corrections word limit. */
    public static final String INPUT_ACTIONS_PROCESSOR_PARAMS_FLAG =
            "input_actions_processor_params";
    public static final String AD_ACTIVATION_TYPE_FLAG = "ad_activation_type";
    /**
     * Grace before Rambler stops after the keyboard deactivates. A rotation deactivates and
     * reactivates the keyboard about 100-150 ms apart; the APK default of 0 ends the session.
     */
    public static final String AGENTIC_DICTATION_DEACTIVATION_DELAY_MS_FLAG =
            "agentic_dictation_deactivation_delay_ms";

    public static final Long RAMBLER_ACTIVATION_TYPE = Long.valueOf(2L);
    public static final long MIN_DEACTIVATION_DELAY_MS = 250L;

    private static final Set<String> BOOLEAN_STOCK_ROUTE_FLAGS =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
                    SHOW_RAMBLER_DICT_SETTINGS_FLAG,
                    ENABLE_VOICE_CORRECTION_LIST_SETTING_FLAG,
                    SHOW_PERSONAL_DICT_BIASING_TOGGLE_FLAG,
                    SHOW_CLEAR_ALL_CORRECTED_WORDS_FLAG,
                    ENABLE_VOICE_CORRECTION_LIST_IMPORT_EXPORT_FLAG,
                    ENABLE_USER_FEATURE_CACHE_FLAG,
                    FILTER_RAMBLER_CONTRIBUTED_INPUT_VIEW_SESSION_FLAG,
                    ENABLE_RAMBLER_TOOLBAR_AT_CURSOR_POSITION_FLAG,
                    ENABLE_RAMBLER_AL_TOOLBAR_FLAG,
                    ENABLE_AGENTIC_DICTATION_FLAG)));

    private static final Set<String> TOOLS = new HashSet<>(Arrays.asList(
            "jetson_surrounding_text_length_limit",
            "jetson_max_session_duration_seconds",
            "agentic_dictation_enable_auto_parallel_retry",
            "enable_pcm_audio_caching_for_offline_fallback",
            "jetson_defer_error_propagation_on_network_failure",
            "jetson_enable_cursor_awareness",
            "jetson_send_only_selected_text_if_present",
            "jetson_reselect_after_edit",
            "enable_rambler_al_toolbar_overflow_menu",
            "rambler_preserve_rewritten_text_on_revert",
            "agentic_dictation_enable_app_info_context"));

    private GboardRamblerStockPolicy() {
    }

    /** Phase 0 diagnostics: recovery-relevant flags whose effective value is logged once. */
    private static final Set<String> OBSERVED = new HashSet<>(Arrays.asList(
            "agentic_dictation_ignore_start_of_speech",
            "agentic_dictation_max_server_retries",
            "jetson_no_network_fallback_strategy",
            "agentic_dictation_cancel_dictation_on_voice_unavailable_field",
            "agentic_dictation_persist_ui_on_keyboard_switch",
            "agentic_dictation_show_interrupt_error_message_upon_deactivation",
            "jetson_lite_asr_completion_timeout_seconds",
            "jetson_timeout_warning_seconds"));
    private static final Set<String> LOGGED = Collections.synchronizedSet(new HashSet<String>());

    public static Object maybeForceStockRouteValue(String flagName, Object originalResult) {
        Object result = forceStockRouteValue(flagName, originalResult);
        if ((OBSERVED.contains(flagName) || TOOLS.contains(flagName)
                || AGENTIC_DICTATION_DEACTIVATION_DELAY_MS_FLAG.equals(flagName))
                && LOGGED.add(flagName)) {
            RamblerEditorSession.log("flag " + flagName + " effective=" + result
                    + (java.util.Objects.equals(result, originalResult) ? "" : " native=" + originalResult));
        }
        return result;
    }

    private static Object forceStockRouteValue(String flagName, Object originalResult) {
        if (TOOLS.contains(flagName)) return RamblerEnhancementsSettings.override(flagName, originalResult);
        if (ENABLE_AGENTIC_DICTATION_FLAG.equals(flagName)) {
            return originalResult instanceof Boolean
                            && GboardRamblerOfficialSelectionRuntime
                                    .shouldEnableAgenticDictation()
                    ? Boolean.TRUE
                    : originalResult;
        }
        if (BOOLEAN_STOCK_ROUTE_FLAGS.contains(flagName)) {
            return originalResult instanceof Boolean ? Boolean.TRUE : originalResult;
        }
        if (AD_ACTIVATION_TYPE_FLAG.equals(flagName)) {
            return originalResult instanceof Long ? RAMBLER_ACTIVATION_TYPE : originalResult;
        }
        if (USER_FEATURE_CACHE_FEATURES_FLAG.equals(flagName)) {
            return originalResult instanceof byte[]
                    ? GboardRamblerVoiceCorrectionsConfig.withMuseStatsFeature(
                            (byte[]) originalResult)
                    : originalResult;
        }
        if (INPUT_ACTIONS_PROCESSOR_PARAMS_FLAG.equals(flagName)) {
            return originalResult instanceof byte[]
                    ? GboardRamblerVoiceCorrectionsConfig.withMuseStatsWordLimit(
                            (byte[]) originalResult)
                    : originalResult;
        }
        if (AGENTIC_DICTATION_DEACTIVATION_DELAY_MS_FLAG.equals(flagName)) {
            return originalResult instanceof Long
                            && ((Long) originalResult).longValue() < MIN_DEACTIVATION_DELAY_MS
                    ? Long.valueOf(MIN_DEACTIVATION_DELAY_MS)
                    : originalResult;
        }
        return originalResult;
    }

    public static boolean isTargetFlagName(String flagName) {
        return TOOLS.contains(flagName) || BOOLEAN_STOCK_ROUTE_FLAGS.contains(flagName)
                || USER_FEATURE_CACHE_FEATURES_FLAG.equals(flagName)
                || INPUT_ACTIONS_PROCESSOR_PARAMS_FLAG.equals(flagName)
                || AD_ACTIVATION_TYPE_FLAG.equals(flagName)
                || AGENTIC_DICTATION_DEACTIVATION_DELAY_MS_FLAG.equals(flagName);
    }
}
