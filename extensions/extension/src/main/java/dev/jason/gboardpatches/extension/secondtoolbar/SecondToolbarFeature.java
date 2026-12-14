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
        rows.add(new ToggleRow("Toolbar shortcut", "Restart Gboard after changing this option",
                true, s.toolbarToggleEnabled, v -> writeToolbarToggleEnabled(c,v)));
        rows.add(new ToggleRow("Close after successful action", "Pin to keep open",
                true, s.autoCloseAfterTap, v -> writeAutoCloseAfterTap(c,v)));
        rows.add(new NavigationRow("Edit buttons", "Tap to move or remove. Open Gboard once to load its catalog.",
                true, () -> edit(host, s, new ArrayList<>(s.selectedTokens))));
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

    private void edit(FeatureHost host,Snapshot state,List<String> order) {
        Context c = host.getContext();
        Map<String,String> names = new LinkedHashMap<>();
        names.put(PIN_TOKEN,"Pin toolbar");
        for (CatalogEntry item : state.catalog) names.put(item.token,item.label);
        List<String> labels = new ArrayList<>();
        for (String key : order) labels.add(names.getOrDefault(key,key));
        List<String> available = new ArrayList<>(names.keySet());
        available.removeAll(order);
        if (order.size() < MAX_SELECTED_TOKENS)
            for (String key : available) labels.add("+ " + names.get(key));
        new AlertDialog.Builder(c).setTitle("Second toolbar").setItems(labels.toArray(new String[0]),(d,i) -> {
            if (i >= order.size()) {
                order.add(available.get(i-order.size()));
                edit(host,state,order);
                return;
            }
            new AlertDialog.Builder(c).setTitle(labels.get(i))
                    .setItems(new String[]{"Move up","Move down","Remove"},(dialog,action) -> {
                        if (action == 2) order.remove(i);
                        else Collections.swap(order,i,Math.max(0,Math.min(order.size()-1,i+action*2-1)));
                        edit(host,state,order);
                    }).setOnCancelListener(dialog -> edit(host,state,order)).show();
        }).setPositiveButton("Save",(d,i) -> { writeSelectedTokens(c,order); refresh(host); })
          .setNeutralButton("Reset",(d,i) -> edit(host,state,new ArrayList<>(defaultTokens())))
          .setNegativeButton(android.R.string.cancel,null).show();
    }
}
