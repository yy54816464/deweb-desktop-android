package com.deweb.shell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/**
 * Trampoline for home-screen shortcuts created by the shell.
 *
 * Exported because launchers start it, but nothing is trusted from the intent
 * alone: a shortcut opens silently only when its URL is in the pinned set.
 * Any other caller gets an explicit confirmation dialog first.
 */
public class ShortcutEntryActivity extends Activity {
    static final String EXTRA_URL = "url";
    static final String EXTRA_TITLE = "title";
    static final String EXTRA_CHAIN = "chain";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        final String url = intent == null ? "" : stringExtra(intent, EXTRA_URL);
        final String title = intent == null ? "" : stringExtra(intent, EXTRA_TITLE);
        final String chain = intent == null ? "" : stringExtra(intent, EXTRA_CHAIN);

        if (!MainActivity.isLegalAccepted(this)) {
            openMain();
            return;
        }
        if (!PinSites.isValidUrl(url) || PinSites.isOfficialHost(url)) {
            Toast.makeText(this, "快捷方式已失效，请从 DeWEB 桌面重新固定", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        final String siteUrl = url.trim();
        final String siteTitle = PinSites.cleanTitle(title, PinSites.hostOf(siteUrl));
        final String siteChain = PinSites.normalizeChain(chain);
        // Some launchers never deliver the requestPinShortcut callback; the
        // shortcut itself is proof the user accepted it.
        PinSites.reconcilePinnedShortcuts(this);
        if (PinSites.isPinned(this, siteUrl)) {
            // The pinned metadata is authoritative; ignore forged extras.
            String[] pinned = PinSites.pinnedEntry(this, siteUrl);
            String launchTitle = pinned == null
                    ? siteTitle : PinSites.cleanTitle(pinned[0], siteTitle);
            String launchChain = pinned == null
                    ? siteChain : PinSites.normalizeChain(pinned[1]);
            launchSite(siteUrl, launchTitle, launchChain, true);
            return;
        }
        confirmExternal(siteUrl, siteTitle, siteChain);
    }

    private static String stringExtra(Intent intent, String key) {
        try {
            String value = intent.getStringExtra(key);
            return value == null ? "" : value;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void openMain() {
        try {
            Intent main = new Intent(this, MainActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(main);
        } catch (Throwable ignored) {}
        finish();
    }

    private void confirmExternal(final String url, final String title, final String chain) {
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.DeWebGlassDialog)
                .setTitle("打开外部快捷方式？")
                .setMessage(url + "\n\n该快捷方式不是由 DeWEB 桌面固定的站点。"
                        + "继续将打开该站点的独立窗口；该窗口不连接 DeWEB 钱包。")
                .setPositiveButton("打开", (d, w) -> launchSite(url, title, chain, false))
                .setNegativeButton("取消", (d, w) -> finish())
                .setCancelable(true)
                .create();
        dialog.setOnCancelListener(d -> finish());
        dialog.show();
        GlassUi.hideOtherOverlays(dialog.getWindow());
        try { GlassUi.hardenTree(dialog.getWindow().getDecorView()); } catch (Throwable ignored) {}
        try { GlassUi.secureDialog(dialog, PrivacyPrefs.isEnabled(this)); } catch (Throwable ignored) {}
    }

    private void launchSite(String url, String title, String chain, boolean floatShortcut) {
        // Hide a Desk task the OEM launcher may have started alongside us.
        MainActivity.hideForShortcutLaunch();
        try {
            // A dedicated SiteActivity with its own taskAffinity; see the
            // manifest. This keeps OEM launchers from joining the Desk task.
            Intent site = new Intent(this, ShortcutSiteActivity.class);
            site.putExtra("url", url);
            site.putExtra("title", title);
            site.putExtra("chain", chain);
            // A shortcut keeps its own OKX session, separate from Desk sites.
            site.putExtra("wallet_namespace", "shortcut:" + String.valueOf(url));
            // Mobile UA/viewport: Cloudflare Turnstile rejects the desktop UA
            // fingerprint used by the Desk's desktop mode. The site's top bar
            // still has the 桌面/手机 toggle for sites that need desktop.
            site.putExtra("desktop", false);
            // Only a URL the user actually pinned gets the floating overlay;
            // external intents that merely passed the confirmation dialog open
            // an ordinary independent window.
            if (floatShortcut) site.putExtra("shortcut_floating", true);
            // Do not join the Desk task: otherwise the launcher would bring
            // MainActivity to the foreground before the site, which users see
            // as "the main site opens together with the shortcut".
            site.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            startActivity(site);
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开站点", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
