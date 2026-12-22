package com.deweb.shell;

/**
 * SiteActivity launched from a home-screen shortcut.
 *
 * It has its own taskAffinity in AndroidManifest.xml. Some OEM launchers
 * (Honor) ignore FLAG_ACTIVITY_MULTIPLE_TASK and otherwise place the site in
 * the Desk's MainActivity task; the different affinity guarantees a separate
 * task even on those launchers, so hiding/finishing the Desk cannot drag the
 * site with it and the Desk cannot appear behind the site.
 */
public class ShortcutSiteActivity extends SiteActivity {
}
