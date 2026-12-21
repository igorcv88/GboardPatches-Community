package dev.jason.gboardpatches.extension.atmention;

import android.content.Context;

import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.CommandRow;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.DangerRow;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.Feature;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.FeatureHost;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.InfoRow;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.NavigationRow;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.PanelStyle;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.RefreshPolicy;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.Row;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.Screen;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.Section;
import dev.jason.gboardpatches.extension.settings.GboardPatchesSettingsContract.SectionStyle;

import java.util.ArrayList;
import java.util.List;

/**
 * "Manage @ mentions": list, add, edit and remove the handles and domains offered in the
 * suggestion strip. Learning and suggesting are untouched; editing an entry keeps its count and
 * last-used time, so what was learned keeps its ranking.
 */
public final class AtMentionSettingsPage implements Feature {
    private static final String TITLE = "Manage @ mentions";
    private static final String SUMMARY =
            "Handles and email domains offered after typing @. Example: add @team or @company.com.";

    @Override
    public String getEntryTitle() {
        return TITLE;
    }

    @Override
    public String getEntrySummary() {
        return SUMMARY;
    }

    @Override
    public Screen buildScreen(FeatureHost host) {
        Context context = host.getContext();
        List<Row> items = new ArrayList<>();
        for (AtMentionStore.Entry entry : AtMentionStore.readEntriesRanked(context)) {
            items.add(new NavigationRow(entry.token, summary(entry), true,
                    () -> GboardPatchesSettingsContract.openFeature(host, entryPage(entry.token))));
        }
        if (items.isEmpty()) {
            items.add(new InfoRow("No entries yet",
                    "Type or dictate an @handle twice, or add one above.", true));
        }
        List<Section> sections = new ArrayList<>();
        sections.add(section("Add", null, new CommandRow("Add @ mention",
                "Example: grok, @team or company.com (the @ is added for you).", true,
                () -> GboardPatchesSettingsContract.showTextInputDialog(host, "Add @ mention",
                        "@handle or domain", "", value -> report(host, AtMentionStore.addManual(context, value))))));
        sections.add(section("Saved (" + AtMentionStore.countLearned(context) + "/"
                + AtMentionStore.MAX_ENTRIES + ")", null, items.toArray(new Row[0])));
        sections.add(section("Cleanup", null, new DangerRow("Remove all", "Deletes every saved @ mention.", true,
                () -> {
                    AtMentionStore.clearAll(context);
                    GboardPatchesSettingsContract.refresh(host);
                }, "Remove all @ mentions?", "All saved handles and domains will be deleted.")));
        return new Screen(TITLE, "Gboard Patches", TITLE, SUMMARY, List.of(), sections,
                RefreshPolicy.none(), PanelStyle.FLAT);
    }

    private static Feature entryPage(String token) {
        return new Feature() {
            @Override
            public String getEntryTitle() {
                return token;
            }

            @Override
            public String getEntrySummary() {
                return "Edit or remove this @ mention.";
            }

            @Override
            public Screen buildScreen(FeatureHost host) {
                Context context = host.getContext();
                String current = currentToken(context, token);
                List<Section> sections = new ArrayList<>();
                sections.add(section("Edit", null,
                        new CommandRow("Rename", "Keeps how often it was used.", true,
                                () -> GboardPatchesSettingsContract.showTextInputDialog(host, "Rename",
                                        "@handle or domain", current, value -> {
                                            report(host, AtMentionStore.rename(context, current, value));
                                        })),
                        new DangerRow("Remove", "Stops suggesting this @ mention.", true,
                                () -> {
                                    AtMentionStore.forgetToken(context, current);
                                    GboardPatchesSettingsContract.refresh(host);
                                }, "Remove " + current + "?", "It can be learned again if you type it.")));
                return new Screen(current, "Gboard Patches", current, getEntrySummary(), List.of(), sections,
                        RefreshPolicy.none(), PanelStyle.FLAT);
            }
        };
    }

    /** The stored spelling (the page may outlive a rename). */
    private static String currentToken(Context context, String token) {
        for (AtMentionStore.Entry entry : AtMentionStore.readEntries(context)) {
            if (entry.token.equalsIgnoreCase(token)) {
                return entry.token;
            }
        }
        return token;
    }

    private static String summary(AtMentionStore.Entry entry) {
        return (entry.isEmailDomain() ? "Email domain" : "Handle") + " \u2022 used " + entry.count
                + (entry.count == 1 ? " time" : " times");
    }

    private static void report(FeatureHost host, int result) {
        String message;
        switch (result) {
            case AtMentionStore.EDIT_OK:
                GboardPatchesSettingsContract.refresh(host);
                return;
            case AtMentionStore.EDIT_DUPLICATE:
                message = "That @ mention already exists";
                break;
            case AtMentionStore.EDIT_FULL:
                message = "Limit of " + AtMentionStore.MAX_ENTRIES + " entries reached";
                break;
            case AtMentionStore.EDIT_MISSING:
                message = "That entry no longer exists";
                break;
            default:
                message = "Not a valid @ mention (letters, digits, . _ - only)";
                break;
        }
        GboardPatchesSettingsContract.showMessage(host, message);
    }

    private static Section section(String title, String description, Row... rows) {
        List<Row> list = new ArrayList<>();
        for (Row row : rows) {
            list.add(row);
        }
        return new Section(title, description, SectionStyle.DEFAULT, list);
    }
}
