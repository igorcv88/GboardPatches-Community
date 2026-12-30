package dev.jason.gboardpatches.extension.editingaccesspoints;

/** Bridge called from the patched pointer tracker on every native auto-repeat dispatch. */
public final class BackspaceRepeatHaptics {
    private BackspaceRepeatHaptics() {}

    public static void onNativeRepeat() {
        TypingAssist.markNativeRepeat();
    }
}
