package dev.jason.gboardpatches.extension.secondtoolbar;

import android.app.AlertDialog;
import android.content.Context;
import java.util.*;
import java.util.function.IntConsumer;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.*;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarSettings.*;
import static dev.jason.gboardpatches.extension.secondtoolbar.GboardSecondToolbarConfig.*;
import static dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.refresh;

public final class SecondToolbarFeature implements Feature {
    public String getEntryTitle() { return "Second toolbar"; }
    public String getEntrySummary() { return "Buttons, layout and automatic closing"; }
    public boolean isAvailable(Context c) {
        return GboardPatchesFeatureAvailability.hasFeature(c,
                GboardPatchesFeatureAvailability.FEATURE_EDITING_ACCESS_POINTS);
    }

    public Screen buildScreen(FeatureHost host) {
        Context c = host.getContext();
        Snapshot s = read(preferencesOrNull(c));
        List<Row> rows = new ArrayList<>();
        rows.add(new ToggleRow("Show second toolbar", "", true, s.enabled, v -> writeEnabled(c,v)));
        rows.add(new ToggleRow("Close after successful action", "Pin to keep open",
                true, s.autoCloseAfterTap, v -> writeAutoCloseAfterTap(c,v)));
        rows.add(new NavigationRow("Edit buttons", "Drag the handles to reorder. Open Gboard once to load its catalog.",
                true, () -> new SecondToolbarEditor(c).show(() -> refresh(host))));
        String[] positions = {POSITION_ABOVE, POSITION_BELOW};
        String[] alignments = {ALIGNMENT_LEFT, ALIGNMENT_CENTER, ALIGNMENT_EVEN};
        rows.add(choice(host,"Position",s.position,positions,i -> writePosition(c,positions[i])));
        rows.add(choice(host,"Alignment",s.alignment,alignments,i -> writeAlignment(c,alignments[i])));
        int[] counts = {0,3,4,5,6,7,8,9,10};
        rows.add(choice(host,"Visible buttons",s.visibleCount == 0 ? "Match primary" : ""+s.visibleCount,
                new String[]{"Match primary","3","4","5","6","7","8","9","10"},i -> writeVisibleCount(c,counts[i])));
        rows.add(percent(host,"Icon size",s.iconScalePercent,50,v -> writeIconScalePercent(c,v)));
        rows.add(percent(host,"Row height",s.rowHeightPercent,0,v -> writeRowHeightPercent(c,v)));
        return new Screen(getEntryTitle(),"Community",getEntryTitle(),getEntrySummary(),
                List.of(),List.of(new Section("Layout",rows)));
    }

    private Row percent(FeatureHost host,String title,int value,int min,IntConsumer save) {
        String[] labels = new String[(150-min)/5+1];
        for (int i=0;i<labels.length;i++) labels[i] = (min+i*5)+"%";
        return choice(host,title,value+"%",labels,i -> save.accept(min+i*5));
    }

    private Row choice(FeatureHost host,String title,String summary,String[] labels,IntConsumer save) {
        return new NavigationRow(title,summary,true,() -> new AlertDialog.Builder(host.getContext())
                .setTitle(title).setItems(labels,(d,i) -> { save.accept(i); refresh(host); }).show());
    }
}
