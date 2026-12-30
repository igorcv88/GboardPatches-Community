#!/data/data/com.termux/files/usr/bin/sh
# Coletor Termux contínuo para validação física pós-build 173 (PR #51).
# - Sem timeout automático (roda até Enter vazio ou Ctrl+C).
# - Marcadores opcionais: digite uma nota + Enter para gravar em markers.tsv.
# - Enter vazio encerra imediatamente e mata processos logcat de forma limpa sem travar.

set -u

TS="$(date +%Y%m%d_%H%M%S)"
PID="$$"
BASE_DIR="${HOME}/storage/downloads"
if [ ! -d "$BASE_DIR" ]; then
    BASE_DIR="${HOME}"
fi
OUT="${BASE_DIR}/Gboard_PR51_post173_${TS}_${PID}"
ARCHIVE="${OUT}.tar.gz"

mkdir -p "$OUT"

LOGCAT_PIDS=""
CLEANED=0

collect_build_info() {
    {
        echo "timestamp=$TS"
        echo "device=$(getprop ro.product.model 2>/dev/null || true)"
        echo "android=$(getprop ro.build.version.release 2>/dev/null || true)"
        echo "sdk=$(getprop ro.build.version.sdk 2>/dev/null || true)"
        echo "animator_duration_scale=$(settings get global animator_duration_scale 2>/dev/null || true)"
        echo "--- dumpsys package com.google.android.inputmethod.latin ---"
        dumpsys package com.google.android.inputmethod.latin 2>/dev/null | grep -E "versionCode|versionName|firstInstallTime|lastUpdateTime|dev\.jason\.gboardpatches" || true
    } >"$OUT/build_info.txt" 2>&1
}

filter_logs() {
    RAW="$OUT/raw.log"
    if [ ! -f "$RAW" ]; then
        return
    fi
    grep -E "RamblerSession|RamblerEnhancements|GboardRamblerAutoStop|GboardPatchesBuild|AgenticDictation|ParallelBatch|AudioCache" "$RAW" >"$OUT/rambler.log" 2>/dev/null || true
    grep -E "WritingToolsTrace|gboard-writing-tools|GenAiGrpcClient|ConversationalRewrite|JarvisPrompt" "$RAW" >"$OUT/writing_tools.log" 2>/dev/null || true
    grep -E "GboardPatchesBlur|FrostedGlass|SemBlurInfo|ImePerformanceMetrics" "$RAW" >"$OUT/frosted_glass.log" 2>/dev/null || true
    grep -E "ClipboardRichContent|ClipboardLinks|TermuxClipboard" "$RAW" >"$OUT/clipboard.log" 2>/dev/null || true
    grep -E "AndroidRuntime|FATAL EXCEPTION|SIGSEGV|SIGABRT|ANR in com\.google\.android\.inputmethod\.latin" "$RAW" >"$OUT/crash.log" 2>/dev/null || true
}

cleanup() {
    if [ "$CLEANED" -eq 1 ]; then
        return
    fi
    CLEANED=1

    if [ -n "$LOGCAT_PIDS" ]; then
        # Termina processos logcat diretamente (sem pipelines/subshells) para nunca pendurar.
        kill -TERM $LOGCAT_PIDS 2>/dev/null || true
        sleep 0.2
        kill -KILL $LOGCAT_PIDS 2>/dev/null || true
    fi

    echo ""
    echo "[coletor] Filtrando logs e coletando metadados do build..."
    collect_build_info
    filter_logs

    (cd "$(dirname "$OUT")" && tar -czf "$ARCHIVE" "$(basename "$OUT")") 2>/dev/null || true
    echo "[coletor] Concluído!"
    echo "[coletor] Pasta:   $OUT"
    echo "[coletor] Arquivo: $ARCHIVE"
    exit 0
}

trap cleanup INT TERM

printf "timestamp\tmarker\n" >"$OUT/markers.tsv"

# Limpa buffer antigo para coleta limpa (não falha se restrito).
logcat -c </dev/null >/dev/null 2>&1 || true

# Inicia logcat gravando direto em arquivo com stdin </dev/null (sem pipes em background).
logcat -v threadtime -b main -b crash </dev/null >"$OUT/raw.log" 2>&1 &
LOGCAT_PIDS="$!"

echo "============================================================"
echo " Coletor Contínuo PR #51 (pós-173) iniciado (PID $LOGCAT_PIDS)"
echo " Pasta: $OUT"
echo "------------------------------------------------------------"
echo " - Digite uma etiqueta + Enter para gravar em markers.tsv"
echo " - Pressione Enter VAZIO para encerrar imediatamente"
echo "============================================================"

while true; do
    printf "marcador> "
    if ! IFS= read -r line; then
        break
    fi
    if [ -z "$line" ]; then
        break
    fi
    NOW="$(date +%H:%M:%S.%3N 2>/dev/null || date +%H:%M:%S)"
    printf "%s\t%s\n" "$NOW" "$line" >>"$OUT/markers.tsv"
    echo "  [marcado $NOW] $line"
done

cleanup
