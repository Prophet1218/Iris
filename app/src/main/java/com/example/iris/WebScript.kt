package com.example.iris

/**
 * Script injected into every instagram.com page: hides the site's own bottom bar and "open the
 * app" banners (our glass bar replaces them), keeps room under the content for the glass bar,
 * and reports the profile link so the Profile tab can open the right page.
 */
object WebScript {

    fun build(bottomCssPx: Int): String = SRC.replace("%BOTTOM%", bottomCssPx.toString())

    private const val SRC = """
(function(){
  var B = %BOTTOM%;
  if (window.__iris) { window.__iris.setBottom(B); return; }
  var RES = {'explore':1,'reels':1,'reel':1,'direct':1,'accounts':1,'stories':1,'p':1,'create':1,
             'about':1,'legal':1,'emails':1,'challenge':1,'web':1,'session':1};
  var style = document.createElement('style');
  function css(){
    return '[data-iris-hide]{display:none!important}' +
      'body{padding-bottom:' + B + 'px!important}' +
      'html,body{overscroll-behavior-y:none}' +
      '::-webkit-scrollbar{display:none!important}' +
      '*{-webkit-tap-highlight-color:transparent}';
  }
  function put(){
    style.textContent = css();
    var h = document.head || document.documentElement;
    if (h && style.parentNode !== h) h.appendChild(style);
  }
  function fixedAncestor(el){
    var n = 0;
    while (el && el !== document.body && el !== document.documentElement && n < 10) {
      var cs = getComputedStyle(el);
      if (cs.position === 'fixed' || cs.position === 'sticky') return el;
      el = el.parentElement; n++;
    }
    return null;
  }
  var sent = null;
  function scan(){
    put();
    var links = document.querySelectorAll('a[href="/explore/"],a[href="/reels/"],a[href^="/direct/inbox"]');
    for (var i = 0; i < links.length; i++) {
      var a = links[i];
      if (a.closest('[data-iris-nav]')) continue;
      var f = fixedAncestor(a);
      if (!f) continue;
      var r = f.getBoundingClientRect();
      if (r.height > 0 && r.height < 140 && r.bottom >= window.innerHeight - 4) {
        f.setAttribute('data-iris-nav', '1');
        f.setAttribute('data-iris-hide', '1');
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
    for (var k = 0; k < apps.length; k++) {
      var g = fixedAncestor(apps[k]);
      if (g) g.setAttribute('data-iris-hide', '1');
    }
  }
  var queued = false;
  function queue(){
    if (queued) return;
    queued = true;
    requestAnimationFrame(function(){ queued = false; try { scan(); } catch (e) {} });
  }
  window.__iris = { setBottom: function(b){ B = b; put(); queue(); } };
  new MutationObserver(queue).observe(document.documentElement, {childList: true, subtree: true});
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', queue); else queue();
})();
"""

    const val PAUSE_MEDIA = "document.querySelectorAll('video,audio').forEach(function(v){try{v.pause()}catch(e){}});"

    /** Scrolls to the top; returns "1" if it had to scroll, "0" if the page was already there. */
    const val SCROLL_TOP = """
(function(){
  var y = window.scrollY || document.documentElement.scrollTop || 0;
  if (y > 0) { window.scrollTo({top: 0, behavior: 'smooth'}); return 1; }
  return 0;
})()
"""
}
