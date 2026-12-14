import android.content.Context;
import android.view.inputmethod.EditorInfo;
import java.util.ArrayList;
import java.util.Collection;

/** JVM-only reflection fixtures for the migrated symbol-footer contracts. */
final class gzo {
    final Context c;
    gzo(Context context) { c = context; }
    public wyx a(EditorInfo info, boolean includeHidden) {
        return new wyx(java.util.List.of());
    }
}

final class qge {
    final String m;
    qge(String name) { m = name; }
}

final class ojs {
    final qge c;
    ojs(qge type) { c = type; }
}

final class wyx extends ArrayList<Object> {
    static int copyCalls;
    wyx(Collection<?> values) { super(values); }
    public static wyx n(Collection<?> values) {
        copyCalls++;
        return new wyx(values);
    }
}
