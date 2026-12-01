# Update 3 changes (after QA round 2)
Built, not compiled or run by the author. Test on the phone.

1. Ctrl/Alt/Shift chords (Ctrl+A, Ctrl+Shift+P, Ctrl+Shift+B ...) and F1-F12 are sent to the page as real key events (ModWebView.sendJsKey). All latched modifiers combine.
2. "Show Local" button removed. Open Folder starts the Android folder picker directly; VS Code's own dialog stays underneath if you cancel.
3. Default workspace /storage/emulated/0/.VScoderoid-Pro + .nomedia. All-files access is no longer required (normal storage permission, or continue without).
4. Folder picked outside the workspace: opened directly when writable, otherwise copied into the app and synced back (SafMirror). The default workspace is never changed.
5. Terminal long-press opens VS Code's terminal context menu (touch long-press becomes a contextmenu event).
6. Editor settings no longer symlinked into public storage; real private files; theme Dark+ locked as default. No helper symlinks are created any more.
7. /usr/bin files without the execute bit (the cmake 0600 case) are fixed after every apt install (apt hook fix-perms.sh).
8. Status bar scrolls as a whole; menu submenus open on tap without raising the keyboard (unverified).
9. Not fixed: debugger skipping the breakpoint (cause unknown).
