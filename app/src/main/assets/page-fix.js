/* Keeps the wallpaper file input usable in older cached web builds. */
(function () {
  'use strict';
  function mobileShell() {
    try {
      if (window.top !== window) return;
      if (!window.matchMedia || !window.matchMedia('(max-width: 720px)').matches) return;
      localStorage.setItem('deweb.desktop.mode.v1', 'mobile');
      var style = document.getElementById('deweb-mobile-shell-fix');
      if (!style) {
        style = document.createElement('style');
        style.id = 'deweb-mobile-shell-fix';
        style.textContent = '#modeBtn,#mDesk,#mobileReturn{display:none!important}';
        (document.head || document.documentElement).appendChild(style);
      }
    } catch (e) {}
  }
  function apply() {
    try {
          var id = 'deweb-android-page-fix';
      if (!document.getElementById(id)) {
        var style = document.createElement('style');
        style.id = id;
        style.textContent = '.wallupload{position:relative!important;overflow:hidden!important}' +
          '.wallupload input{display:block!important;position:absolute!important;left:0!important;top:0!important;' +
          'width:100%!important;height:100%!important;opacity:0!important;cursor:pointer!important;font-size:0!important;z-index:2!important}';
        (document.head || document.documentElement).appendChild(style);
      }
      var label = document.querySelector('.wallupload');
      var input = document.getElementById('wallFile');
      if (label && input && !label.__dewebFileFix) {
        label.__dewebFileFix = true;
        label.addEventListener('click', function (e) {
          if (e.target !== input) {
            e.preventDefault();
            input.click();
          }
        }, true);
      }
    } catch (e) {}
  }
  mobileShell();
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', apply);
  else apply();
  setTimeout(apply, 600);
})();

/* Android shell: add "pin to home screen" to the Web Desk context menu.
   Top frame only, and only on the official Web Desk origin. The button is
   rendered only when the native side exposes the pin capability, so the same
   asset injected into SiteActivity's hidden background page stays inert. */
(function () {
  'use strict';
  if (window.top !== window) return;
  if (location.hostname !== 'app.dewebdesk.link') return;

  var lastTarget = null;
  var menuHooked = false;

  try {
    window.dewebShell = window.dewebShell || {};
    if (typeof window.dewebShell.pinSite !== 'function') {
      window.dewebShell.pinSite = function (payload) {
        payload = payload || {};
        try {
          window.dewebBridge.postMessage(JSON.stringify({
            id: 'pin-' + Date.now(),
            method: 'deweb_pin_site',
            params: [String(payload.url || ''), String(payload.title || ''),
                     String(payload.chain || 'web')]
          }));
        } catch (e) {}
      };
    }
  } catch (e) {}

  function closestTarget(node) {
    try {
      return node && node.closest ? node.closest('[data-open],[data-name]') : null;
    } catch (e) { return null; }
  }
  function nameOf(el) {
    if (!el) return null;
    return el.getAttribute('data-open') || el.getAttribute('data-name');
  }

  document.addEventListener('pointerdown', function (e) {
    var name = nameOf(closestTarget(e.target));
    if (name) lastTarget = name;
  }, true);
  document.addEventListener('contextmenu', function (e) {
    lastTarget = nameOf(closestTarget(e.target));
  }, true);

  function resolveSite(name) {
    if (!name) return null;
    var app = null;
    try {
      var list = window.apps;
      if (list && typeof list.length === 'number') {
        for (var i = 0; i < list.length; i++) {
          if (list[i] && list[i].name === name) { app = list[i]; break; }
        }
      }
    } catch (e) {}
    if (app) {
      var url = '';
      try {
        url = app.url || (typeof window.gwUrl === 'function' ? window.gwUrl(app) : '');
      } catch (e) {}
      var title = '';
      try {
        title = (typeof window.titleOf === 'function' ? window.titleOf(app) : '') ||
                app.zh || app.en || app.name || name;
      } catch (e) {}
      return { url: url, title: title, chain: app.chain || 'web' };
    }
    /* window.apps is an implementation detail. Fall back to the rendered
       card, whose title attribute is the exact gateway URL. */
    try {
      var cards = document.querySelectorAll('.app[data-name]');
      for (var j = 0; j < cards.length; j++) {
        if (cards[j].getAttribute('data-name') !== name) continue;
        var cardUrl = cards[j].getAttribute('title') || '';
        if (!cardUrl) return null;
        var nm = cards[j].querySelector('.nm');
        return { url: cardUrl, title: nm ? nm.textContent : name, chain: 'web' };
      }
    } catch (e) {}
    return null;
  }

  function nativePin(site) {
    if (!site || !site.url) return;
    try {
      if (window.dewebNative && typeof window.dewebNative.pinSite === 'function') {
        window.dewebNative.pinSite(site.url, site.title || '', site.chain || 'web');
        return;
      }
      if (window.dewebShell && typeof window.dewebShell.pinSite === 'function') {
        window.dewebShell.pinSite(site);
      }
    } catch (e) {}
  }

  /* Capture phase: read the target before the Desk's own menu handler closes
     the menu and clears its private ctxName. Do not stop propagation. */
  document.addEventListener('click', function (e) {
    var btn = null;
    try {
      btn = e.target && e.target.closest
        ? e.target.closest('#ctxMenu [data-ctx="pin"]') : null;
    } catch (err) {}
    if (!btn) return;
    // The Web Desk now owns the #ctxPin item; only handle our fallback item
    // for an older deployed Web Desk page.
    if (btn.id === 'ctxPin') return;
    nativePin(resolveSite(lastTarget));
  }, true);

  function clampMenu() {
    var menu = document.getElementById('ctxMenu');
    if (!menu || !menu.classList.contains('on')) return;
    var vh = window.innerHeight || document.documentElement.clientHeight;
    var vw = window.innerWidth || document.documentElement.clientWidth;
    var top = parseFloat(menu.style.top);
    var left = parseFloat(menu.style.left);
    if (!isNaN(top)) {
      var maxTop = Math.max(6, vh - menu.offsetHeight - 6);
      if (top > maxTop) menu.style.top = maxTop + 'px';
    }
    if (!isNaN(left)) {
      var maxLeft = Math.max(6, vw - menu.offsetWidth - 6);
      if (left > maxLeft) menu.style.left = maxLeft + 'px';
    }
  }

  function canPin() {
    // Android-only: the native shell injects __dewebPinSupported from
    // ShortcutManager.isRequestPinShortcutSupported(). Fail closed when the
    // flag is absent (SiteActivity's background Desk) so no pin item can leak
    // onto unsupported devices. No copy-config fallback exists.
    if (window.__dewebPinSupported !== true) return false;
    return !!(window.dewebNative && typeof window.dewebNative.pinSite === 'function');
  }

  function ensure() {
    try {
      var menu = document.getElementById('ctxMenu');
      if (!menu) return;
      var style = document.getElementById('deweb-pin-style');
      if (!style) {
        style = document.createElement('style');
        style.id = 'deweb-pin-style';
        style.textContent = '#ctxMenu.on{max-height:calc(100vh - 12px);overflow-y:auto}';
        (document.head || document.documentElement).appendChild(style);
      }
      if (!canPin()) {
        var stale = document.getElementById('dewebPinItem');
        if (stale && stale.parentNode) stale.parentNode.removeChild(stale);
        return;
      }
      if (!menu.querySelector('[data-ctx="pin"]')) {
        var btn = document.createElement('button');
        btn.type = 'button';
        btn.id = 'dewebPinItem';
        btn.setAttribute('data-ctx', 'pin');
        btn.textContent = '固定到手机桌面';
        menu.appendChild(btn);
      }
      if (!menuHooked) {
        menuHooked = true;
        try {
          var mo = new MutationObserver(function () { setTimeout(clampMenu, 0); });
          mo.observe(menu, { attributes: true, attributeFilter: ['class', 'style'] });
        } catch (e) {}
      }
    } catch (e) {}
  }

  var tries = 0;
  function boot() {
    ensure();
    if (++tries < 20) setTimeout(boot, 500);
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot);
  } else {
    boot();
  }
})();
