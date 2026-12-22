package com.deweb.shell;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Receives the result of ShortcutManager.requestPinShortcut. The boolean
 * returned by requestPinShortcut only means the request was sent; the user's
 * accept/cancel decision arrives here. Only RESULT_OK may grant the silent
 * shortcut allowlist entry.
 */
public class PinResultReceiver extends BroadcastReceiver {
    static final String ACTION = "com.deweb.shell.PIN_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (getResultCode() != Activity.RESULT_OK) return;
        String url = intent.getStringExtra(ShortcutEntryActivity.EXTRA_URL);
        String title = intent.getStringExtra(ShortcutEntryActivity.EXTRA_TITLE);
        String chain = intent.getStringExtra(ShortcutEntryActivity.EXTRA_CHAIN);
        if (!PinSites.isValidUrl(url) || PinSites.isOfficialHost(url)) return;
        PinSites.rememberPinned(context, url, title, chain);
    }
}
