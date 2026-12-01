package com.vscoderoid.app

/** JavaScript/CSS injected into the code-server page after it loads. */
object WebInjection {

    /** Gives the focused editor/terminal textarea focus (used before showing the soft keyboard). */
    const val FOCUS_INPUT = "(function(){var a=document.activeElement;" +
        "var ok=a&&a!==document.body&&(a.tagName==='TEXTAREA'||a.tagName==='INPUT'||a.isContentEditable);" +
        "if(!ok){a=document.querySelector('.monaco-editor.focused textarea')||" +
        "document.querySelector('.xterm-helper-textarea')||document.querySelector('.monaco-editor textarea');}" +
        "if(a&&a.focus)a.focus();})();"

    val PAGE_SCRIPT = """
(function(){
  if (window.__vscAndroidInit) return;
  window.__vscAndroidInit = true;

  /* ---- phone layout: the whole status bar and the editor tab strip scroll sideways ---- */
  var s = document.createElement('style');
  s.textContent =
    '.monaco-workbench .part.statusbar{overflow-x:auto!important;overflow-y:hidden!important;scrollbar-width:none;touch-action:pan-x!important}' +
    '.monaco-workbench .part.statusbar::-webkit-scrollbar{display:none}' +
    '.monaco-workbench .part.statusbar *{touch-action:pan-x!important}' +
    '.monaco-workbench .part.statusbar .items-container{flex-wrap:nowrap!important;flex-shrink:0!important;overflow:visible!important;width:auto!important;min-width:max-content!important}' +
    '.monaco-workbench .part.statusbar .statusbar-item{flex-shrink:0!important;white-space:nowrap!important}' +
    '.monaco-workbench .part.editor>.content .editor-group-container>.title .tabs-container{overflow-x:auto!important;scrollbar-width:none}' +
    '.monaco-workbench .part.editor>.content .editor-group-container>.title .tabs-container::-webkit-scrollbar{display:none}';
  (document.head || document.documentElement).appendChild(s);

  /* ---- Open Folder: start the Android folder picker straight away (the dialog stays underneath as a fallback) ---- */
  function titleOf(w){ var t = w.querySelector('.quick-input-title'); return t ? (t.textContent || '').trim() : ''; }
  function isOpenFolder(title){ return /open\s+folder/i.test(title); }
  function scan(){
    document.querySelectorAll('.quick-input-widget').forEach(function(w){
      var visible = w.style.display !== 'none';
      if (visible && isOpenFolder(titleOf(w))) {
        if (!w.__vscAsked) { w.__vscAsked = true; if (window.VSCAndroid) window.VSCAndroid.pick('folder'); }
      } else if (!visible) { w.__vscAsked = false; }
    });
  }
  function attach(w){
    if (w.__vscObs) return;
    w.__vscObs = true;
    new MutationObserver(function(){ clearTimeout(w.__vscT); w.__vscT = setTimeout(scan, 60); })
      .observe(w, {childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class'], characterData: true});
  }
  function ensure(){ document.querySelectorAll('.quick-input-widget').forEach(attach); scan(); }
  new MutationObserver(function(){ clearTimeout(window.__vscEnsure); window.__vscEnsure = setTimeout(ensure, 120); })
    .observe(document.body, {childList: true, subtree: true});
  ensure();

  /* ---- long-press in the terminal opens VS Code's terminal context menu (Copy, Paste, Select All, Clear...) ---- */
  (function(){
    var timer = null, sx = 0, sy = 0, target = null;
    function inTerm(el){ return el && el.closest && el.closest('.xterm, .terminal-wrapper, .terminal-outer-container'); }
    function cancel(){ clearTimeout(timer); }
    document.addEventListener('touchstart', function(e){
      if (e.touches.length !== 1 || !inTerm(e.target)) return;
      var t = e.touches[0]; target = e.target; sx = t.clientX; sy = t.clientY;
      clearTimeout(timer);
      timer = setTimeout(function(){
        var ev = new MouseEvent('contextmenu', {bubbles: true, cancelable: true, composed: true, view: window,
          clientX: sx, clientY: sy, screenX: sx, screenY: sy, button: 2, buttons: 2});
        (document.elementFromPoint(sx, sy) || target).dispatchEvent(ev);
      }, 500);
    }, {passive: true, capture: true});
    document.addEventListener('touchmove', function(e){
      var t = e.touches[0]; if (!t) return;
      if (Math.abs(t.clientX - sx) > 10 || Math.abs(t.clientY - sy) > 10) cancel();
    }, {passive: true, capture: true});
    document.addEventListener('touchend', cancel, {passive: true, capture: true});
    document.addEventListener('touchcancel', cancel, {passive: true, capture: true});
  })();

  /* ---- menu sub-menus (View >, ...) open on tap without the editor taking focus and raising the keyboard ---- */
  document.addEventListener('touchend', function(e){
    var t = e.target && e.target.closest ? e.target.closest('.monaco-menu .action-item') : null;
    if (!t || !t.querySelector('.submenu-indicator')) return;
    e.preventDefault(); e.stopPropagation();
    ['mouseover', 'mousemove', 'mousedown', 'mouseup', 'click'].forEach(function(n){
      t.dispatchEvent(new MouseEvent(n, {bubbles: true, cancelable: true, view: window}));
    });
  }, {capture: true, passive: false});
})();
"""
}
