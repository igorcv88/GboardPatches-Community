package dev.jason.gboardpatches.extension.settings.search;

import android.app.AlertDialog;
import android.content.Context;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SearchView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.Feature;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.FeatureHost;
import static dev.jason.gboardpatches.extension.settings.search.GboardSettingsSearchMatcher.*;

public final class CommunitySettingsSearch {
    private CommunitySettingsSearch() {}

    static final class Entry {
        final Feature feature;
        final String label;
        final Text title, summary;
        int score;
        Entry(Feature feature, String parent) {
            this.feature = feature;
            String name = feature.getEntryTitle();
            label = parent.isEmpty() ? name : parent + " › " + name;
            title = prepare(name);
            summary = prepare(parent + " " + java.util.Objects.toString(feature.getEntrySummary(), ""));
        }
        @Override public String toString() { return label; }
    }

    static List<Entry> index(Context context, List<Feature> roots) {
        List<Entry> entries = new ArrayList<>();
        Set<Feature> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Feature root : roots) add(context, root, "", entries, seen, 0);
        return entries;
    }

    private static void add(Context context, Feature feature, String parent,
            List<Entry> entries, Set<Feature> seen, int depth) {
        if (feature == null || depth > 6 || !seen.add(feature)) return;
        try {
            if (!feature.isAvailable(context)) return;
            Entry entry = new Entry(feature, parent);
            if (entry.title.isEmpty()) return;
            entries.add(entry);
            for (Feature child : feature.getNavigationChildren())
                add(context, child, entry.label, entries, seen, depth + 1);
        } catch (RuntimeException | LinkageError ignored) { /* Optional module unavailable. */ }
    }

    static List<Entry> find(List<Entry> entries, String query) {
        List<String> words = terms(query);
        List<Entry> results = new ArrayList<>();
        next: for (Entry entry : entries) {
            entry.score = 0;
            for (String word : words) {
                int score = Math.max(scoreTitle(word, entry.title), scoreSummary(word, entry.summary));
                if (score == 0) continue next;
                entry.score += score;
            }
            results.add(entry);
        }
        results.sort((a, b) -> Integer.compare(b.score, a.score));
        return results;
    }

    public static boolean show(FeatureHost host, List<Feature> roots, String title,
            String empty, Runnable dismissed) {
        Context context = host.getContext();
        List<Entry> entries = index(context, roots);
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        SearchView search = new SearchView(context);
        search.setIconifiedByDefault(false);
        search.setQueryHint(title);
        search.setSaveEnabled(false);
        layout.addView(search, -1, -2);
        ListView list = new ListView(context);
        TextView noResults = new TextView(context);
        noResults.setText(empty);
        noResults.setGravity(android.view.Gravity.CENTER);
        layout.addView(noResults, -1, -2);
        layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        list.setEmptyView(noResults);
        ArrayAdapter<Entry> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1,
                new ArrayList<>(entries));
        list.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(context).setView(layout)
                .setNegativeButton(android.R.string.cancel, null).create();
        Feature[] chosen = new Feature[1];
        dialog.setOnDismissListener(ignored -> {
            dismissed.run();
            try {
                if (chosen[0] != null && chosen[0].isAvailable(context)) chosen[0].openRootEntry(host);
            } catch (RuntimeException | LinkageError ignoredFeature) { /* Removed while open. */ }
        });
        list.setOnItemClickListener((parent, row, position, id) -> {
            Entry entry = adapter.getItem(position);
            if (entry != null) { chosen[0] = entry.feature; dialog.dismiss(); }
        });
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            public boolean onQueryTextSubmit(String query) { search.clearFocus(); return true; }
            public boolean onQueryTextChange(String query) {
                adapter.setNotifyOnChange(false);
                adapter.clear();
                adapter.addAll(find(entries, query));
                adapter.notifyDataSetChanged();
                return true;
            }
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(-1, -1);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        search.requestFocus();
        return true;
    }
}
