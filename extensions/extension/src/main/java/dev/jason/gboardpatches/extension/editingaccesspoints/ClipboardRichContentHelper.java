package dev.jason.gboardpatches.extension.editingaccesspoints;

import android.content.ClipDescription;
import android.content.Context;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;

import dev.jason.gboardpatches.extension.flagsettings.GboardFlagRuntimeContext;
import dev.jason.gboardpatches.extension.rambler.RamblerEditorSession;

/**
 * Ensures rich-media clipboard commits (such as screenshots pasted from the pill or clipboard
 * history) arrive at the receiving app with a readable FileProvider URI owned by Gboard's UID.
 * Never logs full paths, personal URIs, or image bytes.
 */
final class ClipboardRichContentHelper {
    private static final String TAG = "ClipboardRichContent";
    private static final int MAX_MIRROR_BYTES = 16 * 1024 * 1024;
    private static final long STALE_FILE_MS = 5 * 60 * 1000L;
    private static final String SHARE_DIR = "share_content";
    private static final String FILE_PREFIX = "clip_img_";

    private ClipboardRichContentHelper() {
    }

    static boolean commitContentWithGrant(
            InputConnection target,
            InputContentInfo info,
            int flags,
            Bundle opts) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1 || target == null || info == null) {
            return target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1
                    && target.commitContent(info, flags, opts);
        }
        int effectiveFlags = flags | InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION;
        Uri originalUri = info.getContentUri();
        ClipDescription desc = info.getDescription();
        String mime = (desc != null && desc.getMimeTypeCount() > 0) ? desc.getMimeType(0) : "";
        Context rawCtx = GboardFlagRuntimeContext.resolveContext();
        Context appCtx = rawCtx != null && rawCtx.getApplicationContext() != null
                ? rawCtx.getApplicationContext() : rawCtx;
        String pkg = appCtx != null ? appCtx.getPackageName() : "";
        String editorPkg = RamblerEditorSession.currentPackage();

        InputContentInfo prepared = info;
        boolean mirrored = false;
        boolean readable = true;
        if (appCtx != null && originalUri != null && "content".equals(originalUri.getScheme())) {
            String authority = originalUri.getAuthority();
            boolean ownAuthority = authority != null && !pkg.isEmpty()
                    && authority.equals(pkg + ".fileprovider");
            if (!ownAuthority) {
                Uri mirroredUri = mirrorToShareProvider(appCtx, originalUri, mime);
                if (mirroredUri != null) {
                    prepared = new InputContentInfo(mirroredUri, desc, info.getLinkUri());
                    mirrored = true;
                }
            }
            Uri targetUri = prepared.getContentUri();
            readable = isReadableUri(appCtx, targetUri);
            grantTemporaryRead(appCtx, editorPkg, targetUri);
        }

        boolean ok = target.commitContent(prepared, effectiveFlags, opts);
        if (!ok && mirrored) {
            ok = target.commitContent(info, effectiveFlags, opts);
        }
        logMetadata(originalUri, prepared.getContentUri(), mime, effectiveFlags, mirrored, readable, ok);
        return ok;
    }

    static boolean isReadableUri(Context context, Uri uri) {
        if (context == null || uri == null) {
            return false;
        }
        try (AssetFileDescriptor afd = context.getContentResolver().openAssetFileDescriptor(uri, "r")) {
            return afd != null && afd.getLength() != 0L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void grantTemporaryRead(Context context, String editorPkg, Uri uri) {
        if (context == null || uri == null || editorPkg == null || editorPkg.isEmpty()) {
            return;
        }
        try {
            context.grantUriPermission(editorPkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {
            // IMMS also handles INPUT_CONTENT_GRANT_READ_URI_PERMISSION for IME-owned URIs.
        }
    }

    private static Uri mirrorToShareProvider(Context appCtx, Uri sourceUri, String mime) {
        File dir = new File(appCtx.getFilesDir(), SHARE_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        pruneStaleFiles(dir);
        String ext = extensionForMime(mime);
        File outFile = new File(dir, FILE_PREFIX + System.currentTimeMillis() + ext);
        try (InputStream in = appCtx.getContentResolver().openInputStream(sourceUri)) {
            if (in == null) {
                return null;
            }
            try (FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[16384];
                int total = 0;
                int read;
                while ((read = in.read(buf)) != -1) {
                    total += read;
                    if (total > MAX_MIRROR_BYTES) {
                        outFile.delete();
                        return null;
                    }
                    out.write(buf, 0, read);
                }
                if (total == 0) {
                    outFile.delete();
                    return null;
                }
            }
            File canonical = outFile.getCanonicalFile();
            Uri providerUri = invokeNativeShareUri(appCtx, canonical);
            if (providerUri != null) {
                return providerUri;
            }
            outFile.delete();
            return null;
        } catch (Throwable ignored) {
            outFile.delete();
            return null;
        }
    }

    /**
     * Uses Gboard's own {@code Lgtv;->a(Context, File)} ({@code CrashResistantFileProvider}) as the
     * primary path since AndroidX {@code FileProvider} is obfuscated as {@code Lbkk;} in 18.8.3.
     */
    private static Uri invokeNativeShareUri(Context appCtx, File canonicalFile) {
        try {
            Class<?> gtv = Class.forName("gtv", false, appCtx.getClassLoader());
            Method a = gtv.getMethod("a", Context.class, File.class);
            Object res = a.invoke(null, appCtx, canonicalFile);
            if (res instanceof Uri) {
                return (Uri) res;
            }
        } catch (Throwable ignored) {
        }
        String authority = appCtx.getPackageName() + ".fileprovider";
        try {
            Class<?> fp = Class.forName("androidx.core.content.FileProvider");
            Method getUri = fp.getMethod("getUriForFile", Context.class, String.class, File.class);
            Object res = getUri.invoke(null, appCtx, authority, canonicalFile);
            if (res instanceof Uri) {
                return (Uri) res;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static String extensionForMime(String mime) {
        if (mime == null) return ".png";
        String lower = mime.toLowerCase();
        if (lower.contains("jpeg") || lower.contains("jpg")) return ".jpg";
        if (lower.contains("webp")) return ".webp";
        if (lower.contains("gif")) return ".gif";
        return ".png";
    }

    private static void pruneStaleFiles(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        long cutoff = System.currentTimeMillis() - STALE_FILE_MS;
        for (File f : files) {
            if (f.getName().startsWith(FILE_PREFIX) && f.lastModified() < cutoff) {
                f.delete();
            }
        }
    }

    private static void logMetadata(
            Uri orig, Uri sent, String mime, int flags, boolean mirrored, boolean readable, boolean ok) {
        try {
            String scheme = orig != null ? orig.getScheme() : "null";
            String auth = orig != null ? orig.getAuthority() : "null";
            String sentAuth = sent != null ? sent.getAuthority() : "null";
            Log.i(TAG, "commitContent scheme=" + scheme + " origAuth=" + auth
                    + " sentAuth=" + sentAuth + " mime=" + mime
                    + " flags=" + flags + " mirrored=" + mirrored
                    + " readable=" + readable + " ok=" + ok);
        } catch (Throwable ignored) {
        }
    }
}
