package dev.jason.gboardpatches.extension.settings.search;

import android.content.Context;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.*;

public class CommunitySettingsSearchTest {
    static class Item implements Feature {
        String title;
        boolean enabled = true;
        List<Feature> children = List.of();
        Item(String title) { this.title = title; }
        public String getEntryTitle() { return title; }
        public String getEntrySummary() { return "Keyboard layout"; }
        public boolean isAvailable(Context context) { return enabled; }
        public List<Feature> getNavigationChildren() { return children; }
        public Screen buildScreen(FeatureHost host) { throw new AssertionError("rendered while indexing"); }
    }

    @Test public void visibleFeaturesOnlyWithRankingAndCycleProtection() {
        Item group = new Item("Layout");
        Item sub = new Item("Custom Frosted Glass");
        Item exact = new Item("Frosted Glass");
        Item hidden = new Item("Glass");
        hidden.enabled = false;
        group.children = List.of(sub, exact, hidden, group);
        var index = CommunitySettingsSearch.index(null, List.of(group, sub));
        assertEquals(3, index.size());
        assertSame(exact, CommunitySettingsSearch.find(index, "frosted glass").get(0).feature);
        assertEquals(2, CommunitySettingsSearch.find(index, "glass layout").size());
        assertTrue(CommunitySettingsSearch.find(index, "glass xyzzzzzzz").isEmpty());
    }
}
