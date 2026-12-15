/** Test double for Lmln: records native favorites show/hide calls. */
public class QuickToolbarFakeManager {
    public int shown, hidden;
    public pvy lastReason;
    public static class Holder { public android.view.View j; }
    public final Holder r = new Holder();
    public boolean refuseShow;
    void B(boolean a, boolean b, pvy reason, boolean c) { shown++; lastReason = reason; if (r.j != null && !refuseShow) r.j.setVisibility(android.view.View.VISIBLE); }
    void x(boolean a, boolean b) { hidden++; if (r.j != null) r.j.setVisibility(android.view.View.GONE); }
}
