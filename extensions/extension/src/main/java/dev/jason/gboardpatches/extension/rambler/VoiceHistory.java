package dev.jason.gboardpatches.extension.rambler;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

final class VoiceHistory {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static SQLiteDatabase db;
    static final class Entry {
        long id, time;
        String app, text;
    }
    private static void run(Context c, Consumer<SQLiteDatabase> work) {
        File path = new File(c.getNoBackupFilesDir(), "rambler-history.db");
        IO.execute(() -> {
            try {
                if (db == null) {
                    db = SQLiteDatabase.openOrCreateDatabase(path, null);
                    db.execSQL("CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY, stamp INTEGER, app TEXT, body TEXT)");
                    db.execSQL("CREATE INDEX IF NOT EXISTS expiry ON history(stamp)");
                }
                long days = Math.max(1, RamblerEnhancementsSettings.number("days", 1));
                long now = System.currentTimeMillis();
                long cutoff = days > now / 86400000L ? 0 : now - days * 86400000L;
                db.delete("history","stamp <= ?",new String[]{Long.toString(cutoff)});
                work.accept(db);
            } catch (RuntimeException e) { android.util.Log.w("Rambler","History operation failed"); }
        });
    }
    // The single IO executor serializes the initial partial and its final replacement.
    static final class Draft {
        private long id;
        private final long stamp = System.currentTimeMillis();

        void save(Context context, String pkg, String body) {
            run(context, database -> {
                ContentValues values = new ContentValues();
                values.put("body", body);
                if (id == 0) {
                    values.put("stamp", stamp);
                    values.put("app", pkg);
                    id = database.insertOrThrow("history", null, values);
                } else {
                    // Respect a deletion while recognition was running.
                    if (database.update("history", values, "id=? AND stamp=?",
                            new String[]{Long.toString(id), Long.toString(stamp)}) == 0) return;
                }
                RamblerEditorSession.log("recovery history-written chars=" + body.length());
            });
        }
    }

    static void add(Context c, String app, String text) {
        long now = System.currentTimeMillis();
        run(c, d -> d.execSQL("INSERT INTO history(stamp,app,body) VALUES(?,?,?)",new Object[]{now,app,text}));
    }
    static void remove(Context c, long id) {
        run(c, d -> d.delete("history",id == 0 ? null : "id="+id,null));
    }
    static void page(Context c, String query, long before, Consumer<List<Entry>> callback) {
        run(c, d -> {
            List<Entry> rows = new ArrayList<>();
            try (Cursor cur = d.rawQuery("SELECT id,stamp,app,body FROM history WHERE id<? AND " +
                    "(instr(lower(body),lower(?))>0 OR instr(lower(app),lower(?))>0) ORDER BY id DESC LIMIT 40",
                    new String[]{Long.toString(before),query,query})) {
                while (cur.moveToNext()) {
                    Entry e = new Entry();
                    e.id=cur.getLong(0); e.time=cur.getLong(1); e.app=cur.getString(2); e.text=cur.getString(3);
                    rows.add(e);
                }
            }
            new Handler(Looper.getMainLooper()).post(() -> callback.accept(rows));
        });
    }
}
