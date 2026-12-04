package com.example.iris

import org.json.JSONObject

/**
 * Script injected into every instagram.com page. It
 *  - hides the site's own bottom bar and "open the app" banners (our glass bar replaces them),
 *  - keeps room for the status bar (the glass top band) and the glass bar,
 *  - reports scrolling (the bar collapses, pull-to-refresh knows when the page is at the top),
 *  - applies the content settings (hide ads / suggestions / Reels, AMOLED black, rounded media,
 *    font, size, saving media on long press, autoplay and sound),
 *  - reports the profile link so the Profile tab can open the right page.
 */
object WebScript {

    class Config(
        val statusPx: Int,
        val bottomPx: Int,
        val night: Boolean,
        val s: Settings
    ) {
        fun json(): String = JSONObject().apply {
            put("status", statusPx)
            put("bottom", bottomPx)
            put("night", night)
            put("ads", s.hideAds)
            put("suggested", s.hideSuggestedPosts)
            put("rows", s.hideSuggestionRows)
            put("threads", s.hideThreads)
            put("reels", s.hideReels)
            put("amoled", s.amoled)
            put("round", s.roundMedia)
            put("font", s.font)
            put("zoom", s.zoom / 100.0)
            put("save", s.saveMedia)
            put("autoplay", s.autoplay)
            put("muted", s.startMuted)
        }.toString()
    }

    fun build(c: Config): String = SRC.replace("%CFG%", c.json())

    private const val SRC = """
(function(){
  var C = %CFG%;
  if (window.__iris) { window.__iris.config(C); return; }
  var RES = {'explore':1,'reels':1,'reel':1,'direct':1,'accounts':1,'stories':1,'p':1,'create':1,
             'about':1,'legal':1,'emails':1,'challenge':1,'web':1,'session':1};
  var FONTS = {'system':'sans-serif','serif':'serif','condensed':'sans-serif-condensed','mono':'monospace'};
  var AD = ['Sponsored','Szponzorált','Hirdetés','Ad'];
  var FOLLOW = {'Follow':1,'Követés':1,'Követem':0};
  var ROWS = ['Suggested for you','Suggestions for you','Javasolt neked','Neked javasolt','Javaslatok neked','Javaslatok'];
  var style = document.createElement('style');

  function css(){
    var z = C.zoom || 1;
    var s = '[data-iris-hide]{display:none!important}' +
      'body{padding-top:' + (C.status / z) + 'px!important;padding-bottom:' + (C.bottom / z) + 'px!important}' +
      'html,body{overscroll-behavior-y:none}' +
      '::-webkit-scrollbar{display:none!important}' +
      '*{-webkit-tap-highlight-color:transparent}';
    if (z !== 1) s += 'html{zoom:' + z + '}';
    if (C.night && C.amoled) {
      s += ':root,html,body{background:#000!important}' +
        ':root{--ig-primary-background:0,0,0!important;--ig-secondary-background:0,0,0!important;' +
        '--ig-elevated-background:12,12,12!important;--ig-banner-background:0,0,0!important;' +
        '--ig-highlight-background:18,18,18!important}';
    }
    // Reels: each video fills its page (no grey bars above and below)
    if (/^\/reels?\//.test(location.pathname)) s += 'video{object-fit:cover!important;background:#000!important}';
    if (C.round) s += '[data-iris-media]{border-radius:16px!important;overflow:hidden!important}';
    if (C.font && C.font !== 'default' && FONTS[C.font]) {
      s += 'body,body *:not(svg):not(path){font-family:' + FONTS[C.font] + '!important}';
    }
    return s;
  }
  function put(){
    style.textContent = css();
    var h = document.head || document.documentElement;
    if (h && style.parentNode !== h) h.appendChild(style);
  }
  function fixedAncestor(el){
    var n = 0;
    while (el && el !== document.body && el !== document.documentElement && n < 12) {
      var cs = getComputedStyle(el);
      if (cs.position === 'fixed' || cs.position === 'sticky') return el;
      el = el.parentElement; n++;
    }
    return null;
  }
  function hide(el, why){ if (el) el.setAttribute('data-iris-hide', why || '1'); }
  function unhideAll(){
    var hs = document.querySelectorAll('[data-iris-hide]:not([data-iris-hide="nav"])');
    for (var i = 0; i < hs.length; i++) hs[i].removeAttribute('data-iris-hide');
  }
  // a feed block: the biggest ancestor that doesn't contain a post
  function feedBlock(el){
    var n = 0;
    while (el.parentElement && el.parentElement !== document.body && n < 14 &&
           !el.parentElement.querySelector('article')) { el = el.parentElement; n++; }
    return el;
  }
  // Top bars and full-screen layers (messages, viewers) are fitted between the status bar and
  // the bottom: a full-screen layer gets padding, a small top bar moves under the status bar.
  // On the home feed the top bar ("For you") is not kept: it scrolls away with the page.
  function resetTops(){
    var ts = document.querySelectorAll('[data-iris-top]');
    for (var i = 0; i < ts.length; i++) {
      var e = ts[i];
      e.removeAttribute('data-iris-top');
      ['top', 'position', 'padding-top', 'padding-bottom', 'box-sizing'].forEach(function(p){ e.style.removeProperty(p); });
    }
  }
  function fitTop(){
    var z = C.zoom || 1, S = C.status / z, Bp = C.bottom / z, home = location.pathname === '/';
    var ys = [2, C.status + 2];
    var xs = [window.innerWidth / 2, 12, window.innerWidth - 12];
    for (var a = 0; a < ys.length; a++) for (var b = 0; b < xs.length; b++) {
      var els = document.elementsFromPoint(xs[b], ys[a]);
      for (var i = 0; i < els.length && i < 8; i++) {
        var el = els[i], n = 0;
        while (el && el !== document.body && el !== document.documentElement && n < 14) {
          if (el.hasAttribute('data-iris-top')) break;
          var cs = getComputedStyle(el), pos = cs.position;
          if (pos === 'fixed' || pos === 'sticky' || pos === 'absolute') {
            var r = el.getBoundingClientRect();
            if (pos !== 'sticky' && r.top <= 1 && r.height >= window.innerHeight * 0.85) {
              el.setAttribute('data-iris-top', 'full');
              el.style.setProperty('box-sizing', 'border-box', 'important');
              el.style.setProperty('padding-top', S + 'px', 'important');
              el.style.setProperty('padding-bottom', Bp + 'px', 'important');
              break;
            }
            if (pos !== 'absolute' && r.height < 140 && parseFloat(cs.top) === 0) {
              el.setAttribute('data-iris-top', 'bar');
              if (home) {
                if (pos === 'sticky') el.style.setProperty('position', 'relative', 'important');
                else {
                  // its own parent may already sit lower: measure and place it exactly at the page top
                  el.style.setProperty('position', 'absolute', 'important');
                  el.style.setProperty('top', S + 'px', 'important');
                  var se = document.scrollingElement, sy = se ? se.scrollTop : 0;
                  var off = el.getBoundingClientRect().top + sy - S;
                  if (Math.abs(off) > 0.5) el.style.setProperty('top', (S - off) + 'px', 'important');
                }
              } else {
                el.style.setProperty('top', S + 'px', 'important');
              }
              break;
            }
          }
          el = el.parentElement; n++;
        }
      }
    }
  }
  var lastPath = location.pathname;
  var sent = null;
  function scan(){
    put();
    if (location.pathname !== lastPath) { lastPath = location.pathname; resetTops(); }
    // our glass bar replaces the site's own bottom bar
    var links = document.querySelectorAll('a[href="/explore/"],a[href="/reels/"],a[href^="/direct/inbox"]');
    for (var i = 0; i < links.length; i++) {
      var a = links[i];
      if (a.closest('[data-iris-nav]')) continue;
      var f = fixedAncestor(a);
      if (!f) continue;
      var r = f.getBoundingClientRect();
      if (r.height > 0 && r.height < 140 && r.bottom >= window.innerHeight - 4) {
        f.setAttribute('data-iris-nav', '1');
        hide(f, 'nav');
      }
    }
    var nav = document.querySelector('[data-iris-nav]');
    if (nav) {
      var as = nav.querySelectorAll('a[href]');
      for (var j = as.length - 1; j >= 0; j--) {
        var h = as[j].getAttribute('href') || '';
        var m = h.match(/^\/([A-Za-z0-9._]+)\/$/);
        if (m && !RES[m[1]]) {
          if (sent !== h) { sent = h; try { IrisBridge.profile(h); } catch (e) {} }
          break;
        }
      }
    }
    var apps = document.querySelectorAll('a[href*="play.google.com"],a[href*="apps.apple.com"],a[href^="intent:"]');
    for (var k = 0; k < apps.length; k++) hide(fixedAncestor(apps[k]));
    fitTop();

    var arts = document.querySelectorAll('article');
    for (var q = 0; q < arts.length; q++) {
      var art = arts[q];
      if (art.hasAttribute('data-iris-hide')) continue;
      var head = (art.textContent || '').slice(0, 500);
      if (C.ads) {
        var spans = art.querySelectorAll('header span, header a, div > span');
        var isAd = false;
        for (var t = 0; t < spans.length && t < 40; t++) {
          var tx = (spans[t].textContent || '').trim();
          if (AD.indexOf(tx) >= 0) { isAd = true; break; }
        }
        if (isAd) { hide(art, 'ad'); continue; }
      }
      if (C.suggested) {
        var btns = art.querySelectorAll('header button, header [role="button"]');
        var sug = false;
        for (var b = 0; b < btns.length; b++) if (FOLLOW[(btns[b].textContent || '').trim()]) { sug = true; break; }
        if (!sug && /•\s*(Follow|Követés)/.test(head)) sug = true;
        if (sug) { hide(art, 'sug'); continue; }
      }
      if (C.reels && art.querySelector('a[href*="/reel/"]')) { hide(art, 'reel'); continue; }
      if (C.threads && art.querySelector('a[href*="threads.net"],a[href*="threads.com"]')) { hide(art, 'thr'); continue; }
      if (C.round) {
        var media = art.querySelectorAll('img,video');
        for (var md = 0; md < media.length; md++) {
          if (media[md].offsetWidth > window.innerWidth * 0.55) media[md].setAttribute('data-iris-media', '1');
        }
      }
    }
    if (C.rows && arts.length) {
      var xp = ROWS.map(function(x){ return "normalize-space(.)='" + x + "'"; }).join(' or ');
      var res = document.evaluate('//span[' + xp + ']', document.body, null, XPathResult.ORDERED_NODE_SNAPSHOT_TYPE, null);
      for (var x = 0; x < res.snapshotLength; x++) {
        var el = res.snapshotItem(x);
        if (el.closest('article') || el.closest('[data-iris-hide]')) continue;
        hide(feedBlock(el), 'rows');
      }
    }
    if (C.threads) {
      var th = document.querySelectorAll('a[href*="threads.net"],a[href*="threads.com"]');
      for (var y = 0; y < th.length; y++) {
        if (!th[y].closest('[data-iris-hide]') && arts.length && !th[y].closest('article')) hide(feedBlock(th[y]), 'thr');
      }
    }
    if (C.reels) {
      var rl = document.querySelectorAll('a[href*="/reel/"],a[href="/reels/"]');
      for (var z = 0; z < rl.length; z++) if (!rl[z].closest('article')) hide(rl[z], 'reel');
    }
  }
  var queued = false;
  function queue(){
    if (queued) return;
    queued = true;
    requestAnimationFrame(function(){ queued = false; try { scan(); } catch (e) {} });
  }

  // ---- scrolling: the page itself or a big inner scroller (Reels, messages)
  var acc = 0, top = 1, pending = false;
  function flush(){
    pending = false;
    try { IrisBridge.scroll(acc * (C.zoom || 1), top); } catch (e) {}
    acc = 0;
  }
  document.addEventListener('scroll', function(e){
    var t = e.target;
    var el = (t === document || t === document.documentElement || t === document.body) ? document.scrollingElement : t;
    if (!el || !el.clientHeight) return;
    if (el !== document.scrollingElement && el.clientHeight < window.innerHeight * 0.5) return;
    var y = el.scrollTop;
    var prev = el.__irisY || 0;
    el.__irisY = y;
    acc += y - prev;
    top = y <= 1 ? 1 : 0;
    if (!pending) { pending = true; requestAnimationFrame(flush); }
    if (y < 200) fitTop();
  }, {capture: true, passive: true});

  // ---- saving pictures / videos on long press
  document.addEventListener('contextmenu', function(e){
    if (!C.save) return;
    var els = document.elementsFromPoint(e.clientX, e.clientY);
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      if (el.tagName === 'IMG' && el.offsetWidth > 80) {
        e.preventDefault();
        try { IrisBridge.media(el.currentSrc || el.src, 'image', e.clientX, e.clientY); } catch (x) {}
        return;
      }
      if (el.tagName === 'VIDEO') {
        e.preventDefault();
        var src = el.currentSrc || el.src || '';
        if (!src) { var so = el.querySelector('source'); if (so) src = so.src; }
        try { IrisBridge.media(src, 'video', e.clientX, e.clientY); } catch (x) {}
        return;
      }
    }
  }, true);

  // ---- autoplay and sound
  var lastTap = 0, unmuted = false;
  document.addEventListener('click', function(){ lastTap = Date.now(); }, true);
  document.addEventListener('play', function(e){
    var v = e.target;
    if (!v || v.tagName !== 'VIDEO') return;
    if (C.muted && !unmuted && !v.__irisM) { v.__irisM = 1; v.muted = true; }
    if (!C.autoplay && Date.now() - lastTap > 900) { try { v.pause(); } catch (x) {} }
  }, true);
  document.addEventListener('volumechange', function(e){
    var v = e.target;
    if (v && v.tagName === 'VIDEO' && !v.muted && Date.now() - lastTap < 1500) unmuted = true;
  }, true);

  window.__iris = {
    config: function(c){
      var changed = c.ads !== C.ads || c.suggested !== C.suggested || c.rows !== C.rows ||
        c.threads !== C.threads || c.reels !== C.reels;
      var moved = c.status !== C.status || c.zoom !== C.zoom || c.bottom !== C.bottom;
      C = c;
      if (changed) unhideAll();
      if (moved) resetTops();
      put(); queue();
    }
  };
  new MutationObserver(queue).observe(document.documentElement, {childList: true, subtree: true});
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', queue); else queue();
})();
"""

    const val PAUSE_MEDIA = "document.querySelectorAll('video,audio').forEach(function(v){try{v.pause()}catch(e){}});"

    /** Scrolls to the top; returns 1 if it had to scroll, 0 if the page was already there. */
    const val SCROLL_TOP = """
(function(){
  var done = 0;
  var se = document.scrollingElement;
  if (se && se.scrollTop > 0) { se.scrollTo({top: 0, behavior: 'smooth'}); done = 1; }
  var all = document.querySelectorAll('div');
  for (var i = 0; i < all.length && !done; i++) {
    var d = all[i];
    if (d.scrollTop > 0 && d.clientHeight > window.innerHeight * 0.5) { d.scrollTo({top: 0, behavior: 'smooth'}); done = 1; }
  }
  return done;
})()
"""
}
