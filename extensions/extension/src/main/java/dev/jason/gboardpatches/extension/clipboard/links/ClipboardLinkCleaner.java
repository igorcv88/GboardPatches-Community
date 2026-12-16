package dev.jason.gboardpatches.extension.clipboard.links;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Removes tracking query parameters from a clipboard text that is exactly one HTTP(S) URL.
 * Derived from the upstream clipboard link cleaner (URI, query and fragment handling); unlike it,
 * the {@code si} parameter is tracking only on YouTube, where it is a share id.
 */
public final class ClipboardLinkCleaner {
    private static final Set<String> TRACKING = new HashSet<String>(Arrays.asList(
            "fbclid", "gclid", "dclid", "gbraid", "wbraid", "igshid", "mc_cid", "mc_eid",
            "msclkid", "twclid", "ttclid", "yclid", "_ga", "_gl"));

    private ClipboardLinkCleaner() {
    }

    public static String clean(String text) {
        if (text == null || text.isEmpty() || text.length() > 8192) return text;
        int start = 0;
        int end = text.length();
        while (start < end && Character.isWhitespace(text.charAt(start))) start++;
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) end--;
        String candidate = text.substring(start, end);
        final URI uri;
        try {
            uri = new URI(candidate);
        } catch (Exception malformed) {
            return text;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        String query = uri.getRawQuery();
        if (scheme == null || host == null || query == null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return text;
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        List<String> kept = new ArrayList<String>();
        String[] parameters = query.split("&", -1);
        for (String parameter : parameters) {
            int equals = parameter.indexOf('=');
            String rawName = equals >= 0 ? parameter.substring(0, equals) : parameter;
            if (!isTracking(decode(rawName).toLowerCase(Locale.ROOT), normalizedHost)) {
                kept.add(parameter);
            }
        }
        if (kept.size() == parameters.length) return text;

        int queryStart = candidate.indexOf('?');
        int fragmentStart = candidate.indexOf('#', queryStart);
        StringBuilder cleaned = new StringBuilder(candidate.substring(0, queryStart));
        if (!kept.isEmpty()) {
            cleaned.append('?');
            for (int i = 0; i < kept.size(); i++) {
                if (i > 0) cleaned.append('&');
                cleaned.append(kept.get(i));
            }
        }
        if (fragmentStart >= 0) cleaned.append(candidate.substring(fragmentStart));
        return text.substring(0, start) + cleaned + text.substring(end);
    }

    private static boolean isTracking(String name, String host) {
        if (name.startsWith("utm_") || TRACKING.contains(name)) return true;
        if ("si".equals(name)) {
            return isHost(host, "youtube.com") || isHost(host, "youtu.be")
                    || isHost(host, "youtube-nocookie.com");
        }
        if (isHost(host, "x.com") || isHost(host, "twitter.com")) {
            return "s".equals(name) || "t".equals(name);
        }
        if (host.startsWith("amazon.") || host.contains(".amazon.")) {
            return "ref".equals(name) || "tag".equals(name) || "linkcode".equals(name)
                    || "creative".equals(name) || "camp".equals(name) || "ascsubtag".equals(name)
                    || name.startsWith("ref_") || name.startsWith("pd_rd_") || name.startsWith("pf_rd_");
        }
        return false;
    }

    private static boolean isHost(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static String decode(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8.name());
        } catch (Exception malformed) {
            return raw;
        }
    }
}
