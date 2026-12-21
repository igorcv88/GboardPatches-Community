package dev.jason.gboardpatches.extension.learnwords;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Logical backup of the Learn Typed Words SQLite store. The backup framework is built on
 * preference stores, so the words travel through a transient one: {@link #stage} copies the file
 * into it (gzip + Base64 of a JSON array) right before an export and {@link #clearStaged} empties
 * it right after; on restore the framework writes the backup value into it and
 * {@link #restoreStaged} (the module's post-restore step) merges it into the database and empties
 * it again. The words are never kept in preferences between operations. Only the learned words,
 * their counts and times are stored: no field content, no app, no package.
 */
public final class LearnWordsBackup {
    public static final String PREF_FILE = "gboardpatches_learned_words_backup";
    static final String KEY = "words";

    private LearnWordsBackup() {
    }

    /** Copies the saved words into the staging store. Failure only leaves the module empty. */
    public static void stage(Context context) {
        try {
            List<WordIndex.Entry> rows = WordStore.readAllFromDisk(context);
            SharedPreferences.Editor editor = prefs(context).edit();
            if (rows.isEmpty()) {
                editor.remove(KEY);
            } else {
                editor.putString(KEY, encode(rows));
            }
            editor.commit();
        } catch (Throwable ignored) {
            // The export proceeds without the words rather than failing.
        }
    }

    public static void clearStaged(Context context) {
        try {
            prefs(context).edit().remove(KEY).commit();
        } catch (Throwable ignored) {
            // Nothing to clear.
        }
    }

    /** Post-restore step: merges the staged words into the database and live index. */
    public static boolean restoreStaged(Context context) {
        try {
            String encoded = prefs(context).getString(KEY, null);
            if (encoded == null || encoded.isEmpty()) {
                return true;
            }
            List<WordIndex.Entry> rows = decode(encoded);
            WordStore.mergeIntoDisk(context, rows);
            LearnWordsRuntime.mergeIntoLiveIndex(rows);
            return true;
        } catch (Throwable failure) {
            return false;
        } finally {
            clearStaged(context);
        }
    }

    static String encode(List<WordIndex.Entry> rows) throws Exception {
        JSONArray array = new JSONArray();
        for (WordIndex.Entry row : rows) {
            array.put(new JSONArray().put(row.key).put(row.display).put(row.count).put(row.last));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(array.toString().getBytes("UTF-8"));
        }
        return Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
    }

    static List<WordIndex.Entry> decode(String encoded) throws Exception {
        byte[] raw = Base64.decode(encoded, Base64.NO_WRAP);
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(raw))) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                text.write(buffer, 0, read);
            }
        }
        JSONArray array = new JSONArray(text.toString("UTF-8"));
        List<WordIndex.Entry> rows = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            JSONArray row = array.getJSONArray(i);
            String key = row.getString(0);
            String display = row.getString(1);
            int count = row.getInt(2);
            long last = row.getLong(3);
            if (key.isEmpty() || display.isEmpty() || count < 1 || last < 0) {
                continue;   // Ignore malformed rows instead of failing the whole restore.
            }
            rows.add(new WordIndex.Entry(key, display, count, last));
        }
        return rows;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
    }
}
