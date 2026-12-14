package dev.jason.gboardpatches.extension.toprowswipe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.widget.EditText;
import java.util.*;
import org.json.*;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.*;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesFeatureAvailability;
import dev.jason.gboardpatches.extension.toprowswipe.GboardTopRowSwipeSettings.SlotText;
import dev.jason.gboardpatches.extension.editingaccesspoints.JournalingInputConnection;
import dev.jason.gboardpatches.extension.editingaccesspoints.GboardEditingAccessPointsRuntime;

public final class Snippets implements Feature {
    public static final String PREFIX = "community_snippet_";
    private static final String KEY = "community_snippets_v1";
    private static final int LIMIT = 64;
    public String getEntryTitle() { return "Snippets & Scripts"; }
    public String getEntrySummary() { return "Create groups and pin actions to either toolbar"; }
    public boolean isAvailable(Context c) {
        return GboardPatchesFeatureAvailability.hasFeature(c,GboardPatchesFeatureAvailability.FEATURE_TOP_ROW_SWIPE)
                && GboardPatchesFeatureAvailability.hasFeature(c,GboardPatchesFeatureAvailability.FEATURE_EDITING_ACCESS_POINTS);
    }

    static final class Item {
        final String id;
        String group;
        SlotText slot;
        boolean pinned;
        Item(String id,String group,SlotText slot,boolean pinned) {
            this.id=id;
            this.group=group;
            this.slot=slot;
            this.pinned=pinned;
        }
    }

    static Map<String,Item> decode(String raw) {
        Map<String,Item> items = new LinkedHashMap<>();
        if (raw == null || raw.length()>524288) return items;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i=0;i<Math.min(array.length(),LIMIT);i++) {
                JSONObject o = array.optJSONObject(i);
                if (o==null) continue;
                String id = o.optString("id","");
                if (!id.matches("[0-9a-f]{32}")) continue;
                SlotText slot = new SlotText(o.optString("label",""),o.optString("text",""),
                        o.optBoolean("js",false),o.optString("source",""),o.optInt("ms",0));
                if (slot.displayText.trim().isEmpty()) continue;
                items.putIfAbsent(PREFIX+id,new Item(id,o.optString("group",""),slot,o.optBoolean("pin",false)));
            }
        } catch (JSONException ignored) { items.clear(); }
        return items;
    }

    private static SharedPreferences store(Context c) {
        if (!c.getSystemService(android.os.UserManager.class).isUserUnlocked()) return null;
        return GboardTopRowSwipeSettings.preferences(c);
    }

    private static Map<String,Item> read(Context c) {
        try {
            SharedPreferences p = store(c);
            if (p!=null && new Snippets().isAvailable(c)) return decode(p.getString(KEY,"[]"));
        } catch (RuntimeException ignored) { }
        return new LinkedHashMap<>();
    }

    public static Map<String,String> shortcuts(Context c) {
        Map<String,String> labels = new LinkedHashMap<>();
        for (Item item : read(c).values()) if (item.pinned) labels.put(PREFIX+item.id,item.slot.displayText);
        return labels;
    }

    static String encode(Map<String,Item> items) throws JSONException {
            JSONArray list = new JSONArray();
            for (Item item : items.values()) {
                SlotText s = item.slot;
                list.put(new JSONObject().put("id",item.id).put("group",item.group).put("pin",item.pinned)
                        .put("label",s.displayText).put("text",s.commitText).put("source",s.scriptText)
                        .put("ms",s.timeoutMs).put("js",s.isJavaScript));
            }
            return list.toString();
    }

    static Map<String,Item> mergeImport(Map<String,Item> existing, String raw) throws JSONException {
        if (raw.length() > 525312) throw new JSONException("Oversized");
        JSONObject file = new JSONObject(raw);
        if (!"community-snippets-v1".equals(file.getString("format"))) throw new JSONException("Format");
        JSONArray rows = file.getJSONArray("items");
        Map<String,Item> incoming = decode(rows.toString());
        if (incoming.isEmpty() || incoming.size() != rows.length()) throw new JSONException("Invalid items");
        Map<String,Item> result = new LinkedHashMap<>(existing);
        for (Item item : incoming.values()) {
            if (item.slot.isJavaScript && (item.slot.scriptText.isBlank() || item.slot.timeoutMs <= 0))
                throw new JSONException("Invalid script");
            item.pinned = false;
            result.putIfAbsent(PREFIX + item.id, item);
        }
        if (result.size() > LIMIT || encode(result).length() > 524288) throw new JSONException("Capacity");
        return result;
    }

    static void move(Map<String,Item> items, String key, int step) {
        List<String> keys = new ArrayList<>(items.keySet());
        int from = keys.indexOf(key);
        if (from < 0 || Math.abs(step) != 1) return;
        for (int i = from + step; i >= 0 && i < keys.size(); i += step) {
            if (!items.get(key).group.equals(items.get(keys.get(i)).group)) continue;
            Collections.swap(keys, from, i);
            for (String k : keys) items.put(k, items.remove(k));
            return;
        }
    }

    private static void exportLibrary(FeatureHost host) {
        try {
            String json = new JSONObject().put("format", "community-snippets-v1")
                    .put("items", new JSONArray(encode(read(host.getContext())))).toString();
            GboardPatchesSettingsContract.createTextDocument(host, "snippets.json", "application/json",
                    json, () -> GboardPatchesSettingsContract.showMessage(host, "Snippets exported"));
        } catch (JSONException unavailable) {
            GboardPatchesSettingsContract.showMessage(host, "Could not export snippets");
        }
    }

    private static void importLibrary(FeatureHost host) {
        Context context = host.getContext();
        GboardPatchesSettingsContract.openBinaryDocument(host, new String[]{"application/json"},
                2097152, document -> {
                    try {
                        String raw = new String(document.getData(), java.nio.charset.StandardCharsets.UTF_8);
                        var current = read(context);
                        var merged = mergeImport(current, raw);
                        int count = merged.size() - current.size();
                        if (!(context instanceof Activity activity)) return;
                        activity.runOnUiThread(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            new AlertDialog.Builder(context).setTitle("Import " + count + " new actions?")
                                .setMessage("Existing actions are preserved. Review scripts before pinning them.")
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton("Import", (dialog, which) -> {
                                    try { save(host, mergeImport(read(context), raw)); }
                                    catch (JSONException error) {
                                        GboardPatchesSettingsContract.showMessage(host, "Library capacity exceeded");
                                    }
                                }).show();
                        });
                    } catch (JSONException | RuntimeException error) {
                        GboardPatchesSettingsContract.showMessage(host, "Invalid or oversized snippet library");
                    }
                });
    }

    private static void save(FeatureHost host,Map<String,Item> items) {
        try {
            String raw = encode(items);
            if (decode(raw).size()!=items.size() || !store(host.getContext()).edit().putString(KEY,raw).commit())
                throw new IllegalStateException();
        } catch (Exception failure) {
            android.widget.Toast.makeText(host.getContext(),"Could not save snippets",0).show();
        }
        GboardPatchesSettingsContract.refresh(host);
    }

    public Screen buildScreen(FeatureHost host) {
        Context c = host.getContext();
        Map<String,Item> items = read(c);
        Map<String,List<Row>> groups = new TreeMap<>();
        List<Section> sections = new ArrayList<>();
        sections.add(new Section("Library",List.of(new NavigationRow("New snippet or script",
                "Restart Gboard after pinning or removing shortcuts",items.size()<LIMIT,() -> {
            String id = UUID.randomUUID().toString().replace("-","");
            edit(host,items,new Item(id,"",new SlotText("",""),false));
        }), new NavigationRow("Import JSON", "Add new actions without pinning them", true,
                () -> importLibrary(host)),
                new NavigationRow("Export JSON", "Plain text including all scripts. Store privately.",
                        !items.isEmpty(), () -> exportLibrary(host)))));
        items.forEach((key,item) -> {
            List<Row> rows = groups.computeIfAbsent(item.group,g -> new ArrayList<>());
            rows.add(new NavigationRow(item.slot.displayText,item.slot.isJavaScript ? "QuickJS" : "Text",true,
                    () -> new AlertDialog.Builder(c).setTitle(item.slot.displayText)
                    .setItems(new String[]{"Edit","Move to group",item.pinned?"Unpin":"Pin to toolbar catalog","Delete","Move up","Move down"},(d,i) -> {
                        if (i==0) edit(host,items,item);
                        if (i==1) {
                            EditText group = new EditText(c);
                            group.setSingleLine();
                            group.setText(item.group);
                            new AlertDialog.Builder(c).setTitle("Group").setView(group)
                                    .setPositiveButton("Move",(dialog,n) -> {
                                        item.group=group.getText().toString().trim();
                                        save(host,items);
                                    }).show();
                        }
                        if (i==2) { item.pinned=!item.pinned; save(host,items); }
                        if (i==4 || i==5) {
                            move(items,key,i==4 ? -1 : 1);
                            save(host,items);
                        }
                        if (i==3) new AlertDialog.Builder(c).setTitle("Delete this action?")
                                .setPositiveButton("Delete",(dialog,n) -> { items.remove(key); save(host,items); })
                                .setNegativeButton(android.R.string.cancel,null).show();
                    }).show()));
        });
        groups.forEach((name,rows) -> sections.add(new Section(name.isEmpty()?"Ungrouped":name,rows)));
        return new Screen(getEntryTitle(),"Community",getEntryTitle(),getEntrySummary(),List.of(),sections);
    }

    private static void edit(FeatureHost host,Map<String,Item> items,Item item) {
        if (host.getContext() instanceof Activity a)
            GboardTopRowSwipeSlotEditorDialog.show(a,-1,item.slot,slot -> {
                item.slot=slot;
                items.put(PREFIX+item.id,item);
                save(host,items);
            },() -> {});
    }

    public static boolean invoke(String token) {
        try {
            InputMethodService ime = GboardEditingAccessPointsRuntime.snippetService();
            if (ime==null) return false;
            Item item = read(ime).get(token);
            if (item==null || !item.pinned) return false;
            android.view.inputmethod.InputConnection ic = ime.getCurrentInputConnection();
            if (ic==null) return false;
            if (item.slot.isJavaScript) return GboardQuickJsFeature.runSnippet(ime,ic,token,item.slot);
            if (item.slot.commitText.isEmpty()) return false;
            JournalingInputConnection.scriptBoundary(ic);
            try { return ic.commitText(item.slot.commitText,1); }
            finally { JournalingInputConnection.scriptBoundary(ic); }
        } catch (Throwable ignored) { return false; }
    }
}
