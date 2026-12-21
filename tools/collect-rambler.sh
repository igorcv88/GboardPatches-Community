#!/system/bin/sh
# Rambler / Writing Tools collection. Ends ONLY when you press Enter. No timeout, no background
# logger to stop: the log is read once, at the end, with `logcat -d` (a dump that exits by itself).
# Run in Termux with root:   su -c "sh /path/collect-rambler.sh"      (or adb shell, if shell can read logs)
PKG=dev.jason.com.google.android.inputmethod.latin
OUT=${OUT:-/sdcard/Download}
STAMP=$(date +%Y%m%d_%H%M%S)
DIR=$OUT/Rambler_P0_$STAMP
mkdir -p "$DIR" || { echo "cannot create $DIR"; exit 1; }
START=$(date +"%m-%d %H:%M:%S.000")
logcat -G 16M >/dev/null 2>&1   # larger buffer so a long session is not rolled over (best effort)

collect() {
  # Runs on Enter and again on error/exit: files already written are never lost.
  {
    echo "start=$START"; echo "end=$(date +"%m-%d %H:%M:%S")"
    echo "device=$(getprop ro.product.model) android=$(getprop ro.build.version.release) oneui=$(getprop ro.build.version.oneui)"
    dumpsys package $PKG 2>/dev/null | grep -E "versionName|versionCode|lastUpdateTime" | head -5
    echo "gboardpid=$(pidof $PKG)"
  } > "$DIR/meta.txt" 2>&1
  logcat -d -v threadtime -T "$START" -s RamblerSession:I GboardPatchesBuild:I WritingToolsTrace:I \
      ClipboardRichContent:I GboardRamblerAutoStop:I RamblerEnhancements:I > "$DIR/tags.log" 2>&1
  PID=$(pidof $PKG | cut -d' ' -f1)
  if [ -n "$PID" ]; then logcat -d -v threadtime -T "$START" --pid="$PID" > "$DIR/ime_process.log" 2>&1; fi
  logcat -d -v threadtime -T "$START" -b crash > "$DIR/crash.log" 2>&1
  grep -h "GboardPatchesBuild" "$DIR/tags.log" "$DIR/ime_process.log" 2>/dev/null | tail -1 > "$DIR/build.txt"
  tar -czf "$OUT/Rambler_P0_$STAMP.tar.gz" -C "$OUT" "Rambler_P0_$STAMP" 2>/dev/null
  echo "Saved: $OUT/Rambler_P0_$STAMP.tar.gz"
  echo "Build line: $(cat "$DIR/build.txt")"
}
trap 'collect; exit 1' INT TERM HUP

echo "Collecting from now ($START). Run the exact test steps, then press ENTER here to finish."
read -r _unused
collect
