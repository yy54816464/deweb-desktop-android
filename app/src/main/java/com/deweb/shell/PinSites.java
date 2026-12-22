package com.deweb.shell;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.os.Build;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.util.DisplayMetrics;

import org.json.JSONObject;

import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/**
 * Home-screen pin support for the DeWEB Desktop shell.
 *
 * Pinned site URLs are kept in the shared "deweb_shell" preferences so the
 * exported ShortcutEntryActivity can tell an in-app pinned shortcut apart from
 * an arbitrary external intent. Only URLs the user has pinned are opened
 * silently; anything else needs an explicit confirmation.
 */
final class PinSites {
    static final int MAX_URL_LENGTH = 2048;
    static final int MAX_PINNED_URLS = 200;
    private static final String PREFS = "deweb_shell";
    private static final String KEY_PINNED_URLS = "pinned_urls";
    private static final String KEY_PINNED_META = "pinned_meta";

    private PinSites() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** https only, host required, no user-info, no control/format characters. */
    static boolean isValidUrl(String raw) {
        if (raw == null) return false;
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_URL_LENGTH) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7f) return false;
            int type = Character.getType(c);
            if (type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR) return false;
        }
        try {
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            if (scheme == null) return false;
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!"https".equals(scheme)) return false;
            String host = uri.getHost();
            if (host == null || host.trim().isEmpty()) return false;
            // Reject https://allowed@evil.example style URLs outright.
            if (uri.getUserInfo() != null) return false;
            // canonicalHost rejects backslash/slash/port/control lookalikes and
            // fails closed when IDN conversion cannot produce an ASCII host.
            return !canonicalHost(value).isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * The shell must never turn its own verified main container into a site
     * window: SiteActivity would load the live page without the on-chain check.
     * The wallet's internal asset origin is rejected for the same reason.
     */
    static boolean isOfficialHost(String raw) {
        String host = canonicalHost(raw);
        return host.isEmpty() || OFFICIAL_HOSTS.contains(host);
    }

    private static final Set<String> OFFICIAL_HOSTS = new HashSet<>(Arrays.asList(
            "app.dewebdesk.link",
            "dewebdesk.link",
            "appassets.androidplatform.net"
    ));

    /**
     * Normalize a host the same way a browser does before comparing it with the
     * official hosts: strip trailing dots, map IDN/UTS46 lookalikes (fullwidth
     * letters, ideographic dots) to ASCII, and fail closed on separators or
     * non-ASCII leftovers. Without this, https://app.dewebdesk.link\evil.example
     * or a fullwidth lookalike would bypass isOfficialHost.
     */
    static String canonicalHost(String raw) {
        String host = hostOf(raw);
        if (host == null) return "";
        host = host.trim();
        if (host.isEmpty()) return "";
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c == '\\' || c == '/' || c == '@' || c == ':' || c == '['
                    || c == ']' || c <= 0x20 || c == 0x7f) return "";
            int type = Character.getType(c);
            if (type == Character.CONTROL || type == Character.FORMAT
                    || type == Character.LINE_SEPARATOR
                    || type == Character.PARAGRAPH_SEPARATOR) return "";
        }
        try {
            host = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED);
        } catch (Throwable ignored) {
            return "";
        }
        host = host.toLowerCase(Locale.ROOT);
        while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isEmpty()) return "";
        for (int i = 0; i < host.length(); i++) {
            if (host.charAt(i) > 0x7f) return "";
        }
        return host;
    }

    static String hostOf(String raw) {
        try {
            String host = Uri.parse(raw == null ? "" : raw.trim()).getHost();
            return host == null ? "" : host;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Stable launcher shortcut id derived from the exact URL the user pinned. */
    static String shortcutId(String rawUrl) {
        String url = rawUrl == null ? "" : rawUrl.trim();
        return "site-" + sha256Hex(url).substring(0, 16);
    }

    static String normalizeChain(String raw) {
        if (raw == null) return "web";
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return "web";
        if (v.startsWith("0x")) {
            if ("0xc4".equals(v) || "0x7c".equals(v)) return "xlayer";
            if ("0x38".equals(v)) return "bsc";
            if ("0x1".equals(v)) return "ethereum";
            if ("0x2105".equals(v)) return "base";
            return "web";
        }
        if (v.contains("xlayer") || v.contains("x-layer") || "196".equals(v)) return "xlayer";
        if (v.contains("bsc") || v.contains("bnb") || "56".equals(v)) return "bsc";
        if (v.contains("ethereum") || "eth".equals(v) || "1".equals(v)) return "ethereum";
        if (v.contains("base") || "8453".equals(v)) return "base";
        return "web";
    }

    /** Title text safe for shortcut labels and dialogs. */
    static String cleanTitle(String raw, String fallback) {
        String value = raw == null ? "" : raw;
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            int type = Character.getType(c);
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else if (c >= 0x20 && c != 0x7f
                    && type != Character.CONTROL && type != Character.FORMAT
                    && type != Character.LINE_SEPARATOR
                    && type != Character.PARAGRAPH_SEPARATOR) {
                sb.append(c);
            }
        }
        String title = sb.toString().trim();
        if (title.isEmpty() && fallback != null) title = fallback.trim();
        if (title.length() > 64) title = title.substring(0, 64);
        return title;
    }

    static Set<String> pinnedUrls(Context context) {
        try {
            Set<String> stored = prefs(context).getStringSet(KEY_PINNED_URLS, null);
            return stored == null ? new HashSet<>() : new HashSet<>(stored);
        } catch (Throwable ignored) {
            return new HashSet<>();
        }
    }

    static boolean isPinned(Context context, String rawUrl) {
        if (rawUrl == null) return false;
        return pinnedUrls(context).contains(rawUrl.trim());
    }

    /**
     * Remember a pinned URL plus the title/chain shown when it was pinned.
     * The extra metadata is authoritative for the shortcut entry: a caller
     * that knows the URL cannot change its chain by forging intent extras.
     */
    static void rememberPinned(Context context, String rawUrl, String rawTitle, String rawChain) {
        if (rawUrl == null) return;
        String url = rawUrl.trim();
        if (url.isEmpty()) return;
        Set<String> next = pinnedUrls(context);
        next.add(url);
        if (next.size() > MAX_PINNED_URLS) {
            Iterator<String> it = next.iterator();
            while (next.size() > MAX_PINNED_URLS && it.hasNext()) {
                String candidate = it.next();
                if (!url.equals(candidate)) it.remove();
            }
        }
        JSONObject meta;
        try {
            meta = new JSONObject(prefs(context).getString(KEY_PINNED_META, "{}"));
        } catch (Throwable ignored) {
            meta = new JSONObject();
        }
        try {
            meta.put(url, new JSONObject()
                    .put("title", cleanTitle(rawTitle, hostOf(url)))
                    .put("chain", normalizeChain(rawChain)));
        } catch (Throwable ignored) {}
        try {
            Iterator<String> keys = meta.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!next.contains(key)) keys.remove();
            }
        } catch (Throwable ignored) {}
        try {
            prefs(context).edit()
                    .putStringSet(KEY_PINNED_URLS, new HashSet<>(next))
                    .putString(KEY_PINNED_META, meta.toString())
                    .apply();
        } catch (Throwable ignored) {}
    }

    /**
     * Reconcile the silent-launch allowlist with the launcher's pinned
     * shortcuts. Adds shortcuts the launcher already accepted (some launchers
     * never deliver the requestPinShortcut callback) and drops entries whose
     * icon no longer exists. Safe because only this app can create the
     * shortcuts, and the intent extras come from the shortcut we pinned.
     */
    static void reconcilePinnedShortcuts(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 26) return;
        try {
            ShortcutManager manager = (ShortcutManager) context.getSystemService(Context.SHORTCUT_SERVICE);
            if (manager == null) return;
            Set<String> ids = new HashSet<>();
            Set<String> next = new HashSet<>();
            JSONObject meta;
            try {
                meta = new JSONObject(prefs(context).getString(KEY_PINNED_META, "{}"));
            } catch (Throwable ignored) {
                meta = new JSONObject();
            }
            java.util.List<ShortcutInfo> pinned = manager.getPinnedShortcuts();
            if (pinned == null || pinned.isEmpty()) {
                // The launcher can transiently report zero pinned shortcuts
                // while rebinding. Treat that as "unknown", not "all gone" —
                // clearing here silently dropped the user's whitelist.
                if (!pinnedUrls(context).isEmpty()) return;
                pinned = java.util.Collections.emptyList();
            }
            for (ShortcutInfo shortcut : pinned) {
                if (shortcut == null || shortcut.getId() == null) continue;
                ids.add(shortcut.getId());
                Intent intent = shortcut.getIntent();
                if (intent == null) continue;
                String url = intent.getStringExtra(ShortcutEntryActivity.EXTRA_URL);
                if (!isValidUrl(url) || isOfficialHost(url)) continue;
                if (!shortcut.getId().equals(shortcutId(url))) continue;
                next.add(url);
                if (!meta.has(url)) {
                    try {
                        meta.put(url, new JSONObject()
                                .put("title", cleanTitle(
                                        intent.getStringExtra(ShortcutEntryActivity.EXTRA_TITLE),
                                        hostOf(url)))
                                .put("chain", normalizeChain(
                                        intent.getStringExtra(ShortcutEntryActivity.EXTRA_CHAIN))));
                    } catch (Throwable ignored) {}
                }
            }
            Set<String> stored = pinnedUrls(context);
            for (String url : stored) {
                if (ids.contains(shortcutId(url))) next.add(url);
            }
            try {
                Iterator<String> keys = meta.keys();
                while (keys.hasNext()) {
                    if (!next.contains(keys.next())) keys.remove();
                }
            } catch (Throwable ignored) {}
            prefs(context).edit()
                    .putStringSet(KEY_PINNED_URLS, next)
                    .putString(KEY_PINNED_META, meta.toString())
                    .apply();
        } catch (Throwable ignored) {}
    }

    /** Returns {title, chain} for a pinned URL, or null for legacy entries. */
    static String[] pinnedEntry(Context context, String rawUrl) {
        if (rawUrl == null) return null;
        String url = rawUrl.trim();
        try {
            JSONObject meta = new JSONObject(prefs(context).getString(KEY_PINNED_META, "{}"));
            JSONObject entry = meta.optJSONObject(url);
            if (entry == null) return null;
            return new String[]{
                    entry.optString("title", hostOf(url)),
                    entry.optString("chain", "web")
            };
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** ARGB_8888 rounded-square icon with a white 1-2 character label. */
    static Bitmap makeIcon(String rawTitle, int sizePx) {
        int size = Math.max(48, sizePx);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        String title = cleanTitle(rawTitle, "?");
        String label = labelFor(title);

        paint.setColor(iconColor(title));
        float radius = size * 0.22f;
        canvas.drawRoundRect(new RectF(0, 0, size, size), radius, radius, paint);

        Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        sheen.setColor(0x24FFFFFF);
        canvas.drawRoundRect(new RectF(0, 0, size, size * 0.48f), radius, radius, sheen);

        Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        text.setColor(Color.WHITE);
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(size * (label.length() > 1 ? 0.34f : 0.46f));
        Paint.FontMetrics metrics = text.getFontMetrics();
        float baseline = size / 2f - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(label, size / 2f, baseline, text);

        bitmap.setDensity(DisplayMetrics.DENSITY_XXHIGH);
        return bitmap;
    }

    private static String labelFor(String title) {
        if (title == null || title.isEmpty()) return "?";
        int first = title.codePointAt(0);
        if (first < 0x2E80 && Character.isLetterOrDigit(first)) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < title.length() && sb.length() < 2; ) {
                int cp = title.codePointAt(i);
                if (!Character.isLetterOrDigit(cp)) break;
                sb.appendCodePoint(Character.toUpperCase(cp));
                i += Character.charCount(cp);
            }
            if (sb.length() > 0) return sb.toString();
        }
        return new String(Character.toChars(first));
    }

    private static int iconColor(String seed) {
        byte[] hash = sha256((seed == null ? "" : seed) + "|deweb-pin");
        int hue = (((hash[0] & 0xFF) << 8) | (hash[1] & 0xFF)) % 360;
        return Color.HSVToColor(new float[]{hue, 0.55f, 0.62f});
    }

    private static byte[] sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return digest.digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            byte[] fallback = new byte[32];
            int h = value == null ? 0 : value.hashCode();
            for (int i = 0; i < fallback.length; i++) {
                fallback[i] = (byte) (h >> ((i % 4) * 8));
                h = h * 31 + i;
            }
            return fallback;
        }
    }

    private static String sha256Hex(String value) {
        byte[] hash = sha256(value);
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
