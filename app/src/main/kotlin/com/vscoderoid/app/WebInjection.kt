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

  /* ---- phone layout: let the status bar and the editor tab strip scroll sideways ---- */
  var s = document.createElement('style');
  s.textContent =
    '.monaco-workbench .part.statusbar .items-container{overflow-x:auto!important;overflow-y:hidden!important;flex-wrap:nowrap!important;scrollbar-width:none}' +
    '.monaco-workbench .part.statusbar .items-container::-webkit-scrollbar{display:none}' +
    '.monaco-workbench .part.statusbar .statusbar-item{flex-shrink:0!important}' +
    '.monaco-workbench .part.editor>.content .editor-group-container>.title .tabs-container{overflow-x:auto!important;scrollbar-width:none}' +
    '.monaco-workbench .part.editor>.content .editor-group-container>.title .tabs-container::-webkit-scrollbar{display:none}';
  (document.head || document.documentElement).appendChild(s);

  /* ---- "Show Local" button next to OK in the Open Folder / Open File dialog ---- */
  function titleOf(w){ var t = w.querySelector('.quick-input-title'); return t ? (t.textContent || '').trim() : ''; }
  function kindOf(title){
    if (/open\s+folder/i.test(title)) return 'folder';
    if (/open\s+file/i.test(title)) return 'file';
    return null;
  }
  function findOk(w){
    var c = w.querySelectorAll('a, button, [role="button"], .monaco-button');
    for (var i = 0; i < c.length; i++) { if ((c[i].textContent || '').trim() === 'OK') return c[i]; }
    return null;
  }
  function scan(){
    document.querySelectorAll('.quick-input-widget').forEach(function(w){
      var old = w.querySelector('.vsc-show-local');
      var visible = w.style.display !== 'none';
      var kind = visible ? kindOf(titleOf(w)) : null;
      if (!kind) { if (old) old.remove(); return; }
      var ok = findOk(w);
      if (!ok) return;
      if (old && old.dataset.kind === kind) return;
      if (old) old.remove();
      var b = document.createElement('a');
      b.className = ok.className + ' vsc-show-local';
      b.textContent = 'Show Local';
      b.setAttribute('role', 'button');
      b.dataset.kind = kind;
      b.style.cssText = 'margin-left:6px;background:#2d2d30;color:#ccc;border:1px solid #555;cursor:pointer;white-space:nowrap;';
      b.addEventListener('mousedown', function(e){ e.preventDefault(); e.stopPropagation(); });
      b.addEventListener('click', function(e){
        e.preventDefault(); e.stopPropagation();
        if (window.VSCAndroid) window.VSCAndroid.pick(kind);
      });
      ok.parentNode.insertBefore(b, ok.nextSibling);
    });
  }
  function attach(w){
    if (w.__vscObs) return;
    w.__vscObs = true;
    new MutationObserver(function(){ clearTimeout(w.__vscT); w.__vscT = setTimeout(scan, 80); })
      .observe(w, {childList: true, subtree: true, attributes: true, attributeFilter: ['style', 'class'], characterData: true});
  }
  function ensure(){ document.querySelectorAll('.quick-input-widget').forEach(attach); scan(); }
  new MutationObserver(function(){ clearTimeout(window.__vscEnsure); window.__vscEnsure = setTimeout(ensure, 150); })
    .observe(document.body, {childList: true, subtree: true});
  ensure();
})();
"""
}
