# Swing + JCEF + Lit.js Desktop UI Architecture

**Version:** 1.0  
**Status:** Reference

**History:** Originally written for a JavaFX shell embedding CEF via CEFFX (a JavaFX-native binding).
That combination was a dead end — a locally-built SNAPSHOT with no upstream release cadence — so the
shell moved to Swing/AWT with stock JCEF (`org.cef.*`/`me.friwi:jcefmaven`), the same shape IntelliJ
uses. A second migration then moved the *runtime* under that same shape: from stock OpenJDK +
jcefmaven's downloaded CEF natives to JetBrains Runtime (JBR) + its bundled `jcef` system module —
JBR's own JCEF fork, plus JBR-only features unavailable on stock OpenJDK (`WindowDecorations`'
custom title bar — Rule J-10). This document reflects that Swing/AWT + JBR/JCEF architecture
throughout; see Rule J-3 and Rule D-3 for what changed mechanically.

---

## 1. Overview

This document defines the architecture and development rules for building desktop applications using a Swing/AWT shell with an embedded Chromium browser pane (JCEF) rendering a Lit.js UI. It captures the rationale for each layer and provides binding rules for teams building on this stack.

### 1.1 Core Principle

The OS shell and native integration are the responsibility of Java. The user interface is the responsibility of the web layer. The bridge between them is narrow, explicit, and JSON-based. No layer should reach into another layer's domain.

---

## 2. Architecture Overview

```
┌────────────────────────────────────────────────────────────────┐
│                        Swing/AWT Shell                         │
│                                                                │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │ Native JMenuBar — macOS screen menu; Win/Linux: the same │  │
│  │ bar in the Swing title strip above the browser (J-10)    │  │
│  └──────────────────────────────────────────────────────────┘  │
│                                                                │
│  ┌──────────────────────────────────────────────────────────┐  │
│  │ JFrame (window chrome, resize, title)                    │  │
│  │                                                          │  │
│  │  ┌────────────────────────────────────────────────────┐  │  │
│  │  │            JCEF Browser Panel (windowed)            │ │  │
│  │  │                                                    │  │  │
│  │  │  ┌──────────────────────────────────────────────┐  │  │  │
│  │  │  │               Lit.js Application              │ │  │  │
│  │  │  │                                              │  │  │  │
│  │  │  │ Web Components (Shadow DOM)                  │  │  │  │
│  │  │  │ CSS Grid / Flexbox layouts                   │  │  │  │
│  │  │  │ State management (signals/                   │  │  │  │
│  │  │  │ reactive controllers)                        │  │  │  │
│  │  │  └──────────────────────────────────────────────┘  │  │  │
│  │  │                                                    │  │  │
│  │  └────────────────────────────────────────────────────┘  │  │
│  │                                                          │  │
│  └──────────────────────────────────────────────────────────┘  │
│                                                                │
│ System Tray (java.awt.SystemTray + TrayIcon; Windows/Linux)    │
│ File Dialogs (java.awt.FileDialog, native)                     │
│ OS Notifications                                               │
└────────────────────────────────────────────────────────────────┘
```

### 2.1 Layer Responsibilities

| Layer | Owns | Does Not Own |
|---|---|---|
| Swing/AWT Shell | Window chrome, the menu bar on every platform (and the Windows/Linux title strip it sits in), all keyboard accelerators (global, every platform — Rule M-2), file dialogs, system tray (Windows/Linux), OS notifications, drag-drop from OS, auto-update, the About window (`AboutDialog` — Rule M-1's second carve-out, since the design specifies a standalone native window rather than in-app content) | Any other UI layout or visual design |
| JCEF Bridge | Message routing between Java and JS, thread marshalling, OSR vs windowed mode decision | Business logic, UI state |
| Lit.js UI | All visual layout, component rendering, animations, in-app state, in-app routing, the macOS title bar's notification bell | OS integration, file I/O, native dialogs, keyboard accelerator binding |
| Java Backend | Business logic, data access, background processing, persistence | UI concerns |

---

## 3. Technology Stack

### 3.1 Java Layer

| Component | Technology | Notes |
|---|---|---|
| Window management | Swing `JFrame` | Single primary frame |
| Native menus | Swing `JMenuBar` | `apple.laf.useScreenMenuBar=true` makes it a real screen menu bar on macOS; on Win/Linux the same bar sits in the Swing title bar strip (`TitleStrip`, Rule J-10). Java owns keyboard accelerators everywhere (Rule M-2) |
| File dialogs | `java.awt.FileDialog` | Native OS file panel |
| System tray | `java.awt.SystemTray` + `TrayIcon` | Windows/Linux only (macOS has no tray icon). Absent on some Linux desktops (GNOME 3.26+ without a shell extension); guard on `SystemTray.isSupported()` |
| Embedded browser | JCEF (Java Chromium Embedded Framework) | Windowed mode (see Section 5) |
| JS bridge | JCEF CefMessageRouter | Named handler pattern |
| Threading | `SwingUtilities.invokeLater()` for the EDT | `ExecutorService` for background work |
| Build | Maven | JCEF is JBR's own `jcef` system module, not a Maven dependency (Rule J-3) |

### 3.2 Frontend Layer

| Component | Technology | Notes |
|---|---|---|
| UI framework | Lit 3.x | Web Components, Shadow DOM |
| Language | JavaScript (ES2020+, modules) | JSDoc annotations for editor type hints |
| Build tool | Vite | Fast HMR for development |
| CSS | CSS custom properties + Shadow DOM encapsulation | No CSS-in-JS |
| State management | Lit Reactive Controllers or @lit-labs/context | No external state library required |
| Component library | Custom, ported from the `rbxslicer Design system` design artifact (moved from Claude Design project `9d995832-…`) | See Rule L-9 and `rbxslicer-ui/CLAUDE.md` |

---

## 4. Project Structure

```
project-root/
├── src/
│   └── main/
│       ├── java/
│       │   └── com/example/app/
│       │       ├── App.java                 # Swing/AWT entry point; CefAppBuilder.build() before any window
│       │       ├── shell/
│       │       │   ├── MainWindow.java      # JFrame setup, layout, menu
│       │       │   ├── MenuBarFactory.java  # Native menu construction
│       │       │   ├── TrayManager.java     # System tray (Windows/Linux)
│       │       │   └── WindowStateStore.java # Persist/restore geometry
│       │       ├── browser/
│       │       │   ├── BrowserPanel.java    # JCEF client/browser creation, handlers, JPanel embedding
│       │       │   ├── AppBridge.java       # CefMessageRouter handlers
│       │       │   ├── BridgeContract.java  # Command names, version, payload records
│       │       │   └── ClasspathResourceHandler.java # app:// resource handler (classpath-backed)
│       │       ├── settings/
│       │       │   └── SettingsStore.java   # Preferences, OS-appropriate dirs, migration
│       │       ├── i18n/
│       │       │   └── Messages.java        # ResourceBundle access
│       │       └── service/
│       │           └── ...                  # Business logic, data access
│       └── resources/
│           ├── ui/                          # Production Vite build output (embedded in JAR)
│           │   ├── index.html
│           │   ├── assets/
│           │   └── ...
│           └── i18n/                         # Java-side ResourceBundles
│               └── messages_*.properties
└── ui/                                      # Frontend source (separate workspace)
    ├── src/
    │   ├── components/
    │   │   ├── app-root.js              # Top-level component
    │   │   └── ...
    │   ├── design-system/               # Ported design-system primitives (Rule L-9)
    │   │   └── ...
    │   ├── bridge/
    │   │   ├── java-bridge.js           # All Java bridge calls encapsulated here
    │   │   └── bridge-contract.js       # Command/payload definitions + BRIDGE_VERSION
    │   ├── state/
    │   │   └── app-state.js             # Shared reactive state
    │   ├── locales/                     # @lit/localize message catalogues
    │   └── main.js
    ├── test/                            # web-test-runner component + bridge-mock tests
    ├── index.html
    ├── vite.config.js
    └── jsconfig.json
```

---

## 5. JCEF Configuration Rules

### Rule J-1: Windowed Mode is the Default

Use JCEF in **windowed mode** (`CefClient.createBrowser(url, false, false)`), not OSR (off-screen rendering, the third arg `true`). Windowed mode is simpler, has lower CPU cost, and handles GPU acceleration correctly — the browser owns a real native surface (`CefBrowserWr`), retrieved via `browser.getUIComponent()` and embedded directly into a Swing container. Windowed mode does mean mixing a heavyweight native surface with lightweight Swing components, which has one consequence worth calling out immediately: `JPopupMenu.setDefaultLightWeightPopupEnabled(false)` must be set (in `App.main`, before any menu/dialog is shown) or menus and dialogs will render *behind* the browser surface instead of over it. Only use OSR if you have a specific requirement to apply pixel-level effects to the browser surface before compositing.

### Rule J-2: Single Browser Instance

Create one `CefBrowser` instance for the lifetime of the application. Do not create and destroy browser instances for navigation. Use JS-side routing (hash or history API) to change views.

### Rule J-3: Initialise JCEF Before Building the Shell

Runs on JetBrains Runtime (JBR) — `jcef` is a system module baked into that runtime's own image
(`jrt:/jcef`), not a Maven dependency. `JCefAppConfig.getInstance()` (from `com.jetbrains:jbr-api`'s
sibling module, `com.jetbrains.cef.JCefAppConfig`, exported by JBR's `jcef` module itself) supplies
the app args and `CefSettings` JBR wants — `browser-subprocess-path`/`framework-dir-path`/
`main-bundle-path` all pre-derived from `java.home`, so unlike jcefmaven's `CefAppBuilder` there is
no install/download step:

```java
// In App.main, before any Swing/AWT window is created
JCefAppConfig config = JCefAppConfig.getInstance();
CefSettings settings = config.getCefSettings();
settings.cache_path = /* an OS-appropriate app-data dir, e.g. via Rule P-3 */;
String[] args = config.getAppArgs();

CefApp.addAppHandler(new CefAppHandlerAdapter(args) { /* ... */ }); // must precede getInstance()
CefApp.startup(args);
CefApp cefApp = CefApp.getInstance(args, settings, null);
CefClient client = cefApp.createClient();
CefBrowser browser = client.createBrowser("about:blank", false, false);
```

Two things `JCefAppConfig.getInstance()` leaves for the caller, both confirmed by running the app,
neither obvious from the API surface alone:

- **`settings.cache_path` must be set explicitly.** Left unset, it surfaces as a native
  `"customize CefSettings.root_cache_path"` warning ("may lead to unintended process singleton
  behavior") — harmless to ignore, but silence it with a real path (Rule P-3).
- **`--no-sandbox` must be added to `args`.** Without it, the browser process — running as bare
  `java`, not inside a signed `.app` bundle — SIGTRAPs in thread `CrBrowserMain` right after
  `CefApp` reaches `INITIALIZED`, before first paint. Matches
  [JBR-6668](https://youtrack.jetbrains.com/issue/JBR-6668) ("JCEF macOS: sandbox doesn't work if
  cef binaries are outside the main bundle"). Revisit once the app ships as a jpackaged,
  code-signed `.app` (see Rule D-3).

**macOS: load the CEF framework before anything else starts** (`shell.mac.CefPreload`, the first
line of `App.main`). Loading it swaps the default malloc zone, and a `free()` on another thread
during the swap traps (`SIGTRAP`, `brk` inside `Chromium Embedded Framework` under whatever was
freeing: class loading, the C2 compiler, AppKit). `CefApp.startup` loads it on its own
`CefStartup-thread` while the application is starting, so about one launch in several could die.
Don't move the call later or make it asynchronous.

### Rule J-4: Load UI via a Custom Scheme Handler, Not file:// in a JAR

**Do not** load UI assets with a `file://` URL pointing inside the JAR. JCEF cannot reliably read resources nested in a JAR through `file://` (the `jar:file://...` form is not a navigable origin for Chromium, and a plain `file://` path does not exist on disk for an embedded resource). This is a correctness issue, not a preference — validate it on day one.

Instead, register a **custom scheme** (e.g. `app://`) backed by a `CefResourceHandler` that streams resources from the classpath. This gives a stable, secure origin and works identically whether assets are on disk or in the JAR.

```java
// 1. Register the scheme as standard + secure, before CefApp.startup(), via the app
//    handler added in Rule J-3 (App.java):
CefApp.addAppHandler(new CefAppHandlerAdapter(args) {
    @Override
    public void onRegisterCustomSchemes(CefSchemeRegistrar registrar) {
        registrar.addCustomScheme("app", true, false, false, true, true, false, true);
    }
});

// 2. Serve app:// requests from a resource handler, wired into the client's request
//    handler (BrowserPanel):
client.addRequestHandler(new CefRequestHandlerAdapter() {
    @Override
    public CefResourceRequestHandler getResourceRequestHandler(CefBrowser browser,
        CefFrame frame, CefRequest request, boolean isNavigation, boolean isDownload,
        String requestInitiator, BoolRef disableDefaultHandling) {
        if (!request.getURL().startsWith("app://"))
            return null;
        return new CefResourceRequestHandlerAdapter() {
            @Override
            public CefResourceHandler getResourceHandler(CefBrowser browser,
                CefFrame frame, CefRequest request) {
                return new ClasspathResourceHandler("/ui", request.getURL());
            }
        };
    }
});

// ClasspathResourceHandler:
//  - maps app://ui/index.html  -> classpath:/ui/index.html
//  - sets a bare MIME type from the file extension — see the gotcha below
//  - streams the resource bytes from getResourceAsStream
//  - returns 404 for missing resources
```

**Gotcha, confirmed by running the app:** `CefResponse.setMimeType()` must be given a *bare* media type (`"text/html"`), not one with a charset parameter (`"text/html; charset=utf-8"`). With the charset suffix, stock JCEF/Chromium silently never issues the subresource requests for a document served that way — the page renders as unparsed literal markup instead of executing its `<script>` tags, with no error logged anywhere. Rely on the document's own `<meta charset>` tag instead.

Load the app from the custom scheme in production:

```java
String prodUrl = "app://ui/index.html";
String devUrl  = System.getProperty("dev.ui.url", null);
String loadUrl = devUrl != null ? devUrl : prodUrl;
CefBrowser browser = client.createBrowser(loadUrl, false, false);
```

Pass `-Ddev.ui.url=http://localhost:5173` during development for HMR.

A single fixed origin (`app://ui/`) also makes the navigation allowlist in Rule S-1 and any future Content-Security-Policy straightforward to express — a second host on the same scheme (below) erodes that slightly, but stayed the right call over a second bridge command (Rule B-7).

**A second host on the same scheme is a real option, and needs its own CORS header.** `app://model-mesh/<libraryId>/<modelId>` (`ModelMeshResourceHandler`) serves binary model-mesh bytes to `model-preview.js` this way instead of over the JSON bridge — a multi-megabyte payload has no good shape as a bridge command (see Rule B-7's version-handshake concerns; base64 through the JCEF string bridge roughly triples the byte count and fully buffers on both sides). `ClasspathResourceHandler` discards the URL's host entirely (`classpathPrefix + uri.getPath()`), so adding a second host is a real branch in `BrowserPanel.getResourceRequestHandler`, not just a new prefix.

The gotcha, confirmed the hard way running the real app: **`app://ui` and `app://model-mesh` are different origins** — different host under the same scheme still means different origin, CORS included. A `fetch()` from a page loaded at `app://ui/...` to `app://model-mesh/...` is rejected with "blocked by CORS policy" — 200 responses and 404s alike — unless the second host's handler sets `Access-Control-Allow-Origin` itself on every response. `ClasspathResourceHandler` never needed this (nothing under `app://ui` ever fetches a different host), so it's easy to build a second host's handler by copying that class and missing this entirely; a plain in-browser test (not a headless one — see the async gotcha below) is what actually surfaces it.

**A `CefResourceHandler#open` that defers `callback.Continue()` to another thread does not behave asynchronously in this JCEF build**, despite the API shape suggesting it should. `getResponseHeaders` was confirmed (by temporary tracing) to fire immediately after `open` returns `true`, before a `Continue()` invoked later from a background thread — so any handler needing to serialise real work onto a single dedicated thread (`ModelMeshResourceHandler`'s `model-io`, matching `AppBridge`'s own not-thread-safe-manager contract) must have `open` **block** that `Future` before returning, not fire-and-forget it — the same shape `ClasspathResourceHandler`'s synchronous read already has, just with the actual I/O happening on a different thread than the one that blocks. Confirmed cheap in practice: the largest bundled model (5 MB STL, ~100k triangles) blocks the CEF IO thread for ~27ms. This one is easy to miss because it compiles fine and the failure mode is silent — a resource that resolves correctly still 404s, because `exists`/`data` are read at their field-default (`false`/`null`) before the async write ever lands; nothing throws, nothing logs, until you specifically trace the two callback times against each other.

### Rule J-5: Shut Down JCEF Cleanly

Tear down on the frame's close event, not on a raw process-kill signal — `WindowListener.windowClosing` is the single path both the window's close box and a menu Quit item should funnel through (the Windows/Linux menu Quit and the tray's Quit synthesize the same `WINDOW_CLOSING` event rather than calling teardown directly). The one exception is macOS's application-menu Quit, whose `Desktop` quit handler calls the teardown itself (`MainWindow#onClose`):

```java
frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
frame.addWindowListener(new WindowAdapter() {
    @Override
    public void windowClosing(WindowEvent e) {
        browser.close(true);
        client.dispose();
        cefApp.dispose();
        System.exit(0);
    }
});
```

**Build `CefApp` on the same thread that will later call `dispose()`.** `CefApp.startup()`/
`CefApp.getInstance()` pin CEF's internal UI-thread identity to whichever thread calls them. If
that's a different thread than the one `dispose()` is later called from (e.g. building on `main`
but disposing on the Swing EDT in `windowClosing`), CEF's native shutdown path can close an
internal helper `NSWindow` (`TempWindowMac`, part of its windowed-rendering setup) off Cocoa's
designated UI thread — Cocoa traps (`SIGTRAP`/`EXC_BREAKPOINT`) instead of erroring cleanly, and
the OS reports "quit unexpectedly." Confirmed via macOS crash report
(`~/Library/Logs/DiagnosticReports/java-*.ips`): faulting thread `AWT-EventQueue-0`,
`Context::Destroy()` → `TempWindowMac::~TempWindowMac()` → `-[NSWindow _close]` →
`_NSWMOrderWindow`. Fix: call `startup()`/`getInstance()` from inside the same
`SwingUtilities.invokeLater` that creates the window (`App.java`), not from `main`, so `CefApp`'s
UI-thread identity matches the EDT throughout.

### Rule J-6: Recover from Render Process Crashes

Chromium runs the renderer as a separate subprocess that can crash independently of the JVM. When it does, the pane goes blank but the JVM keeps running, so the app looks dead while appearing healthy. Always install a handler that detects the crash, logs it, and reloads.

```java
client.addRequestHandler(new CefRequestHandlerAdapter() {
    @Override
    public void onRenderProcessTerminated(CefBrowser browser,
        TerminationStatus status, int errorCode, String errorDescription) {
        log.error("Render process terminated: {}", status);
        // JCEF callback threads are safe to call browser.reload() from directly —
        // no EDT marshalling needed here (contrast Rule T-2, which is about touching
        // Swing/AWT components, not CefBrowser calls).
        browser.reload();
    }
});
```

Add a reload-loop guard: if the renderer crashes repeatedly within a short window, stop auto-reloading and surface a recoverable error state rather than spinning.

### Rule J-7: Route JS Console Output into Java Logging

JS `console.*`, native JCEF logs, and Java logs are three separate streams. In production you want one. Capture browser console messages and forward them to the Java logger so issues are diagnosable from a single log.

```java
client.addDisplayHandler(new CefDisplayHandlerAdapter() {
    @Override
    public boolean onConsoleMessage(CefBrowser browser, CefSettings.LogSeverity level,
                                    String message, String source, int line) {
        log.atLevel(mapSeverity(level)).log("[ui] {} ({}:{})", message, source, line);
        return false; // also allow default handling in dev
    }
});
```

### Rule J-8: Suppress the Default Context Menu in Production

Chromium's default right-click menu (Reload, Back, Inspect Element) will appear unless suppressed. Clear it in production; optionally allow it in dev.

```java
client.addContextMenuHandler(new CefContextMenuHandlerAdapter() {
    @Override
    public void onBeforeContextMenu(CefBrowser browser, CefFrame frame,
                                    CefContextMenuParams params, CefMenuModel model) {
        if (!isDev) model.clear();
    }
});
```

The same goes for the other web-page defaults a desktop app must not show:

- **Popups** are refused in Java (`CefLifeSpanHandler.onBeforePopup` returns `true`).
- **Native drag (images, links, selected text), file/link drops and pinch / Ctrl+wheel zoom** are cancelled in the page by `ui/src/state/browser-defaults-guard.js`. Do not build on HTML5 drag-and-drop; use pointer events.
- **Text selection** is off app-wide (`user-select: none` on `app-root`'s host). Opt content the user may need to copy back in with `user-select: text`.

Any application context menus should be implemented in the Lit UI, not via Chromium's menu.

### Rule J-9: Show a Loading State Until the Browser is Ready

JCEF initialisation and first paint take from hundreds of milliseconds to a few seconds. Show a loading overlay, and remove it only when the first load completes. Detect readiness via `onLoadEnd`.

```java
client.addLoadHandler(new CefLoadHandlerAdapter() {
    @Override
    public void onLoadEnd(CefBrowser browser, CefFrame frame, int httpStatusCode) {
        if (frame.isMain()) {
            SwingUtilities.invokeLater(loadingOverlay::hideOverlay);
        }
    }
});
```

The overlay itself must be a **heavyweight** window (`JWindow`), not a lightweight component layered in the same container as the browser panel — same reasoning as Rule J-1's popup gotcha: a lightweight overlay paints *behind* the heavyweight windowed browser surface instead of over it. Give it a timeout fallback so a load that never completes doesn't strand it on screen forever.

### Rule J-10: Custom Title Bar is Full-Bleed, and the Page Never Hears a Click in It

On JBR, `com.jetbrains:jbr-api`'s `WindowDecorations.CustomTitleBar` removes the system title bar
and extends the client area to the top of the frame, with the native macOS traffic lights painted
over it (the IntelliJ look). Gate it on `JBR.isWindowDecorationsSupported()` — off JBR the system
title bar is kept, the supported degraded path, not an error:

```java
CustomTitleBar titleBar = null;
if (JBR.isWindowDecorationsSupported()) {
    titleBar = JBR.getWindowDecorations().createCustomTitleBar();
    titleBar.setHeight(38f); // must be set before setCustomTitleBar
    JBR.getWindowDecorations().setCustomTitleBar(frame, titleBar);
}
```

**macOS only:** `browserPanel` fills the whole content pane (Rule J-1), so it extends under the strip
with no layout change — the browser surface is full-bleed by construction, not by extra code.

**Windows/Linux: the strip is Swing, with the browser below it** (`shell/TitleStrip`, in the content
pane's `NORTH`). There the browser is a native child window (HWND), and Windows hands a mouse event to
the topmost child under the pointer, so a browser covering the strip took every event before the frame's
`WM_NCHITTEST` — which JBR uses for the caption buttons and for dragging — ran: min/max/close did nothing.
`HTTRANSPARENT` cannot pass it through (it only works between windows on one thread, and CEF's is its
own). So `MainWindow` still installs the `CustomTitleBar` (for the caption buttons) but gives
`BrowserPanel`/`AppBridge` a `null` one: the page is told `supported: false`, reserves no strip and
reports no hotspots. `TitleStrip` holds the app icon, then the `JMenuBar`, then a strut as wide as the
caption buttons (`CustomTitleBar#getRightInset`). A component with no mouse listeners counts as title bar
to JBR, so the empty strip and icon drag the window; menus take their own clicks. The strip is coloured
from the page's tokens (`CMD_SET_WINDOW_BACKGROUND`'s `palette`, which the page re-reports on a theme
change or an OS light/dark flip, and Java stores so the next launch opens in it) and tells the caption
buttons the theme through the `controls.dark` property. The menus' drop-downs are painted from the same
tokens (`TitleStrip`'s `ItemUI`/`RuleUI`), in the look of the Lit menu they replaced. `AboutDialog` does the same with an empty Swing strip above its page.

The traffic lights stay live regardless of what is underneath: AppKit draws them in the window's
theme frame, above the content view. Native window drag and double-click-to-maximize work across the
whole strip, over the browser too (`JBR.getWindowMove()`, X11-only, is not involved).

**The browser never sees a mouse event in the strip — not a press, not a hover.** The browser is a
heavyweight native NSView (`browser.getUIComponent()`), and JBR covers the strip
with a native `AWTWindowDragView` (read from `libawt_lwawt.dylib`'s disassembly) that takes every mouse
event there and forwards it to the window's AWT content view, not to the browser underneath; a drag
then starts natively unless `CustomTitleBar`'s hit test (an AWT-dispatch result, or
`CustomTitleBar.forceHitTest(client)`) says the spot is client area. So the page can never hear a
click on its own control in the strip — tried first: no-op listeners on `BrowserPanel`/the browser
`Canvas`, then page-reported hover → `forceHitTest`, neither reached the page because no hover or
press does. What does arrive is the **AWT** mouse event. So the page reports where its clickable parts
are (`CMD_SET_TITLE_BAR_HOTSPOTS`, bridge v58: `window-chrome.js` fires `titlebar-hotspots` with the
bell's rect in CSS px, `app-root.js` forwards it), `BrowserPanel` listens to AWT mouse events for the
frame (`TitleBarHotspots`), and a press on a reported rect is pushed back (`PUSH_TITLE_BAR_PRESS` →
`window.__appBridge.onTitleBarPress(id)` → `window-chrome.press(id)`). While the pointer is over a
rect `forceHitTest(true)` keeps it from starting a native drag or double-click zoom; everywhere else
in the strip native drag works as before. Any new clickable thing in the strip must report itself the
same way and handle `press(id)`. A press in the strip on no rect is pushed as `titlebar`, so pop-overs
can close on it. `forceHitTest` lasts one event only — `Component.dispatchEventImpl` resets the answer to
"title bar" before AWT event listeners run — so it is repeated on every mouse event over a rect,
including the duplicate press. Confirmed on hardware (macOS): AWT delivers the forwarded press as a
`MOUSE_PRESSED`, but twice, ~2 ms apart, so `TitleBarHotspots` treats a repeat within 50 ms as the same press (otherwise a
toggle opens and shuts at once).

Push the current metrics to the JS layer over the bridge (`CMD_GET_TITLE_BAR` /
`PUSH_TITLE_BAR_CHANGED` — see Rule B-7) so the UI can pad its own header around the insets rather
than painting under the traffic lights, and re-push on `WindowStateListener` maximize/restore
transitions (`MainWindow`) — the insets also change when macOS fullscreen hides the traffic lights
entirely, a transition not currently distinguished from an ordinary state change.

### Rule J-11: The Live-Resize Repaint Gap is Accepted, Not Worked Around

Windowed CEF does not repaint at intermediate sizes during a macOS live window-resize drag — the
native surface keeps showing stale/torn content until the drag ends, then pops to the correct
layout. This is a confirmed upstream defect, not ours:
[chromiumembedded/java-cef#447](https://github.com/chromiumembedded/java-cef/issues/447) (duplicate
of #443), reproducing in CEF's own sample applications, with no known fix and no CEF command-line
switch that avoids it. `Toolkit.getDefaultToolkit().setDynamicLayout(true)` (`App.main`) is a
necessary companion fix for the AWT-side half of this — without it, AWT itself only re-lays-out
(and thus only resizes the heavyweight browser component) once the drag ends, compounding the
defect with a second, Java-side delay — keep it set regardless of the rest of this rule. It cannot
make CEF's own compositor paint intermediate frames, though, so the pop remains even with it set.

**A freeze-frame overlay was built and tried, then reverted — it looked worse than the defect it
was meant to hide.** The design: `BrowserPanel` swapped a `CardLayout` between the live browser and
a lightweight panel painting the last frame captured via DevTools
(`browser.getDevToolsClient().executeDevToolsMethod("Page.captureScreenshot", ...)`, since
`CefBrowserWr#createScreenshot` is a hard `UnsupportedOperationException` in windowed mode —
confirmed in the shipped `jbr_jcef-25.0.3` bytecode), debounced so only a genuine live-drag burst of
`componentResized` events armed the freeze (a lone resize — macOS zoom-button animation, fullscreen
transition, `WindowStateStore` restoring saved bounds at startup — never did). `CardLayout.show()`
was confirmed safe for this (it hides the non-current card rather than detaching it, so the browser
component never sees `removeNotify()`/`addNotify()`, and hiding a windowed `CefBrowserWr` is a plain
`setHidden:` plus a forced redisplay, not a compositor stop). On real hardware, though, the swap
itself — the hide/show transition and the frame going visibly stale/stuck for the duration of the
drag — read as more disruptive than the native pop it replaced. Reverted; no freeze-frame code
exists in this module. If this is revisited, the facts above (the `createScreenshot` dead end, the
`CardLayout` safety proof, the DevTools result shape) still hold and don't need re-deriving — but
judge the *result* by eye on real hardware before committing to the approach again, not just by
whether the plumbing works.

The gap itself is therefore currently **accepted, not hidden**: resizing looks bad mid-drag and
corrects itself when the drag ends, exactly as CEF's own sample apps do. Revisit only if OSR (which
Rule J-1 already rejects for this app) becomes acceptable, or if upstream fixes java-cef#447.

---

## 6. Java–JavaScript Bridge Rules

### Rule B-1: All Bridge Calls Are Async

The bridge is always asynchronous. JavaScript calls return a Promise. Java resolves or rejects it. Never block either thread waiting for the other.

### Rule B-2: Use a Single Named Router

Register one `CefMessageRouter` with the function name `javaCall`:

```java
CefMessageRouterConfig config = new CefMessageRouterConfig();
config.jsQueryFunction = "javaCall";
config.jsCancelFunction = "javaCallCancel";
CefMessageRouter router = CefMessageRouter.create(config);
client.addMessageRouter(router);
router.addHandler(new AppBridge(this), true);
```

### Rule B-3: Route by Command Name

All messages are JSON with a `command` field. The handler dispatches by command:

```java
// AppBridge.java
public boolean onQuery(CefBrowser browser, CefFrame frame, long queryId,
                       String request, boolean persistent,
                       CefQueryCallback callback) {
    try {
        JsonObject msg = JsonParser.parseString(request).getAsJsonObject();
        String command = msg.get("command").getAsString();
        switch (command) {
            case "openProject"   -> handleOpenProject(msg, callback);
            case "saveData"      -> handleSaveData(msg, callback);
            case "getAppState"   -> handleGetAppState(msg, callback);
            default              -> callback.failure(404, "Unknown command: " + command);
        }
    } catch (Exception e) {
        callback.failure(500, e.getMessage());
    }
    return true;
}
```

### Rule B-4: Always Marshal to the EDT for UI Operations

```java
private void handleOpenProject(JsonObject msg, CefQueryCallback callback) {
    SwingUtilities.invokeLater(() -> {
        FileDialog dialog = new FileDialog(ownerFrame, "Open project", FileDialog.LOAD);
        dialog.setVisible(true);
        String fileName = dialog.getFile();
        if (fileName != null) {
            File file = new File(dialog.getDirectory(), fileName);
            callback.success(gson.toJson(Map.of("path", file.getAbsolutePath())));
        } else {
            callback.failure(0, "cancelled");
        }
    });
}
```

### Rule B-5: Encapsulate the Bridge on the JS Side

All bridge calls in the UI must go through a single `java-bridge.js` module. No component calls `window.javaCall` directly.

```javascript
// bridge/java-bridge.js

/**
 * @param {string} command
 * @param {object} [payload]
 * @returns {Promise<any>}
 */
function call(command, payload) {
  return new Promise((resolve, reject) => {
    window.javaCall({
      request: JSON.stringify({ command, ...payload }),
      onSuccess: (response) => resolve(JSON.parse(response)),
      onFailure: (_code, msg) => reject(new Error(msg)),
    });
  });
}

export const bridge = {
  openFile: () => call('openFile'),
  saveData: (data) => call('saveData', { data }),
  getAppState: () => call('getAppState'),
};
```

### Rule B-6: Java Pushes State Changes via executeJavaScript

When Java-side events (background jobs, data changes) need to update the UI, Java pushes to JS, not the other way around:

```java
// Call from any thread — marshals correctly
public void pushStateUpdate(String stateJson) {
    browser.executeJavaScript(
        "window.__appBridge.onStateUpdate(" + stateJson + ")",
        browser.getURL(), 0
    );
}
```

On the JS side, expose a stable receiver on `window.__appBridge`:

```javascript
// In app-root.js connectedCallback
window.__appBridge = {
  onStateUpdate: (state) => {
    appState.update(state);
  }
};
```

First production caller: `PrinterDiscoveryCoordinator` pushes `{printers: [...]}` on every
registered-printer change (`PrinterManager#addChangeListener`) and `{discovery: {...}}` on every
network-discovery scan tick, so the Workspace printers panel and the Add Printer modal both stay
current with zero polling. This is also why `AppStateController` (`app-state.js`) had to become a
genuinely shared reactive controller — module-scoped state plus a host `Set`, `update()`
notifying every attached host — rather than the per-instance state it started as: only
`app-root.js` ever receives the push, so any other mounted component reading it needs the same
state object, not its own copy.

### Rule B-7: Define the Bridge Contract Once and Version It

The `onQuery` switch and the JavaScript `bridge` object are two hand-maintained halves of the same contract. They drift: JS calls a command Java no longer handles, or a payload shape changes on one side only. Manage this deliberately.

- **Single source of contract.** Maintain the command names, payload shapes, and response shapes in one place. At minimum, keep a paired `BridgeCommands.java` (records/enums) and `bridge-contract.js` (exported constants + JSDoc typedefs) reviewed together in the same change. Better: generate one from the other, or both from a shared schema (e.g. a small JSON Schema or a `.proto`-style definition).
- **Version handshake on startup.** The UI sends its contract version as its first bridge call; Java compares against its own. On mismatch, fail loudly with a clear diagnostic rather than letting individual commands fail mysteriously later.

```javascript
// First call the UI makes after the bridge is available
const { ok, javaVersion } = await bridge.handshake(BRIDGE_VERSION);
if (!ok) showFatalError(`Bridge version mismatch: ui=${BRIDGE_VERSION}, java=${javaVersion}`);
```

```java
case "handshake" -> {
    int uiVersion = msg.get("version").getAsInt();
    boolean ok = uiVersion == BridgeContract.VERSION;
    callback.success(gson.toJson(Map.of("ok", ok, "javaVersion", BridgeContract.VERSION)));
}
```

- **Unknown commands always fail closed.** Already required by Rule S-3; the handshake makes drift visible at startup instead of at the moment a feature is used.

---

## 7. Lit.js Rules

### Rule L-1: Every Component Uses Shadow DOM

All Lit components use the default `ShadowRoot`. Do not opt out with `createRenderRoot() { return this; }`. Shadow DOM is the style encapsulation boundary — honour it.

### Rule L-2: Declare Bridge-Settable Data in static properties

Data that Java may set directly on a component element must be declared in `static properties`:

```javascript
import { LitElement } from 'lit';

class MyApp extends LitElement {
  static properties = {
    appState: { type: Object },
  };

  constructor() {
    super();
    this.appState = defaultState;
  }
}
customElements.define('my-app', MyApp);
```

Java can then do:

```java
browser.executeJavaScript(
    "document.querySelector('my-app').appState = " + stateJson,
    browser.getURL(), 0
);
```

### Rule L-3: Use Internal-Only Reactive State for Component-Private Data

Data that is purely internal to a component is declared as a reactive property with `state: true`, which keeps it out of the element's attribute/property API:

```javascript
static properties = {
  isExpanded: { state: true },
};
```

### Rule L-4: CSS Custom Properties for Theming

Define all design tokens as CSS custom properties on `:host` or `:root`. Shadow DOM does not block CSS custom properties — they penetrate the boundary and are the correct theming mechanism.

```css
/* app-theme.css — loaded in index.html */
:root {
  --color-primary: #1a73e8;
  --color-surface: #ffffff;
  --color-text: #202124;
  --radius-md: 8px;
  --spacing-md: 16px;
  --font-body: 'Inter', sans-serif;
}
```

### Rule L-5: No Direct DOM Manipulation

Never use `document.querySelector`, `element.innerHTML`, or imperative DOM APIs inside Lit components. All DOM changes go through Lit's reactive render cycle (reactive properties, `state: true` fields, `requestUpdate()`).

### Rule L-6: Shared State via Reactive Controllers or Context

For state shared across unrelated components, use a Reactive Controller or `@lit-labs/context`. Do not use global variables or `window.*` for app state.

```javascript
// state/app-state.js
export class AppStateController {
  constructor(host) {
    this.host = host;
    this._state = defaultState;
    host.addController(this);
  }

  get state() { return this._state; }

  update(newState) {
    this._state = { ...this._state, ...newState };
    this.host.requestUpdate();
  }

  hostConnected() {}
  hostDisconnected() {}
}
```

### Rule L-7: Events for Child-to-Parent Communication

Child components never hold references to parent components. Communication upward is via custom DOM events:

```javascript
// In a child component
this.dispatchEvent(new CustomEvent('item-selected', {
  detail: { id: this.itemId },
  bubbles: true,
  composed: true  // Required to cross Shadow DOM boundary
}));
```

Note `composed: true` is required for events to cross the Shadow DOM boundary.

### Rule L-8: Lazy Load Heavy Components

Use dynamic imports for components that are not in the initial view:

```javascript
// In router or on demand
await import('./components/heavy-report-view.js');
```

### Rule L-9: Components Come From the Design System, Not From Invention

Every visual component, token, and icon in this UI has a counterpart in the `rbxslicer Design
system` design artifact (https://claude.ai/code/artifact/437730e2-058a-4c85-8776-6bbb5570100a;
it replaced the standalone Claude Design project `9d995832-c088-4a5b-bde9-34d650798b0c`, now a
stale copy). Before authoring or changing a Lit component, consult it via the `Artifact` tool —
read-only (`action: "list"`/`"read"` only, files under `project/`; never publish to it) — rather
than inventing markup, colors, or spacing from scratch.

Two consequences that follow directly:

- **No icon library.** Icons come from the design project's own hand-drawn 16×16 set
  (`assets/icons/*.svg`, mirrored in `components/icons/Icon.jsx`'s path registry). Add a missing
  glyph to the local `rbx-icon.js` registry in the same style — do not import Lucide, Heroicons,
  or any icon font.
- **No invented tokens.** Every color, radius, and spacing value must come from the design
  project's `tokens/*.css`. If a value isn't there, it isn't a real token yet — go look, don't
  guess.

`rbxslicer-ui/CLAUDE.md` has the full lookup ladder, the design-system → local component map,
and the React→Lit translation conventions; this rule is the pointer to it, not a duplicate of it.

### Rule L-10: Unsaved Edits Live in a Draft Buffer, Never the Source Object

A component that edits data it doesn't own (an object handed down from a parent, ultimately
sourced from Java) copies it into a component-private draft (`{ state: true }`) on entering edit
mode, and every render reads through the draft — never mutates the object it was given. The
parent owns the actual write: the editing component emits an event carrying the edit; it makes
no bridge call itself.

```javascript
// In the editing component
#enterEdit() {
  this._draft = { ...this.record };   // copy — `this.record` is never mutated
  this._editing = true;
}

#save() {
  this.dispatchEvent(new CustomEvent('record-save', {
    detail: { id: this.record.id, patch: this._draft },
    bubbles: true,
    composed: true,
  }));
}
```

```javascript
// In the parent, which owns the bridge call (Rule B-5)
async #onRecordSave(e) {
  this._records = await bridge.saveRecord(e.detail.id, e.detail.patch); // Java's response is authoritative
}
```

This follows from Rule P-1 (Java owns persistence — the UI's copy is never authoritative) and
Rule L-7 (events, not parent references): a failed write must not have already corrupted the
object every other view of that data is reading, and the editing component staying bridge-free
keeps it testable without a mock bridge. On a rejected write, keep the draft and show the error
inline rather than discarding the user's edit.

---

## 8. Native Menu Integration Rules

**One `JMenuBar`, built by `MenuBarFactory` on every platform; only where it sits differs.** macOS
gets a real AppKit screen menu bar (`apple.laf.useScreenMenuBar=true`) and keeps Settings/Quit/About
in the application menu. Windows and Linux put the same bar in the title bar strip (`TitleStrip`,
Rule J-10), with Settings…/Quit at the end of File and About in a Help menu. Every platform funnels
through the same command-id vocabulary (`file.newProject`, `file.openProject`, `file.quit`,
`help.about`, …) — see `MenuBarFactory.java`'s class Javadoc. The earlier Lit `menu-bar.js` is gone: a
Lit menu cannot live in the strip (Rule J-10). Its drop-downs are painted by `TitleStrip` from the page's tokens, so they follow the app theme or the OS's.

### Rule M-1: Menu Actions Call Into JS, Not Into Java Logic Directly

Menu item handlers push actions to JS, which updates UI state; business logic is then triggered
from JS via bridge calls if needed. A `JMenuItem` click pushes the action on every platform (the
exceptions are below), and an accelerator reaches the same dispatch table — see `app-root.js`'s `_handleMenuAction`.

```java
// MenuBarFactory.java — the Action every platform shares
Action openAction = pushAction("file.openProject", label, KeyEvent.VK_O, browserPanel);
// every platform: new JMenuItem(openAction) added to the JMenuBar (mac: screen menu; else TitleStrip)
```

```javascript
// JS receives and handles — reached by a menu click or an accelerator (pushMenuAction)
window.__appBridge.onMenuAction = (action) => {
  if (action === 'file.openProject') {
    shell.openProject('open');
  }
};
```

Menu text is title case (`rbxslicer` stays lowercase). An item whose availability depends on what
the page shows (close project, delete, group, slice, print control, …) starts disabled in
`MenuBarFactory#statefulAction` and is enabled by the page: the Prepare view and Workspace mode
register what they can do (`state/project-undo.js`, `state/workspace-commands.js`), and
`edit-focus.js` mirrors that into `setMenuState` (Rule M-3). A new such command needs its id in
both `MenuBarFactory` and one of those registries, plus a row in `MenuBarFactory`'s menu lists.

There are four exceptions, all shell lifecycle/native-window concerns rather than JS state
(macOS's **Window** > Minimize/Zoom, which act on the frame directly, and these three):

- **Quit/Exit** — on Windows/Linux its `Action` calls `MainWindow.requestClose()` directly; the
  page's own route is `bridge.requestQuit()` (`CMD_REQUEST_QUIT`), which `AppBridge#handleRequestQuit`
  turns into the identical `WINDOW_CLOSING` event a close-box click fires — one close path, two
  triggers. macOS has no such `Action`: the application menu's Quit goes through the `Desktop` quit
  handler (Rule J-5).
- **Cut / Select all** — native editing commands on the browser surface (`CefFrame#cut/selectAll`
  on the focused frame), not JS state: their `Action`s call `BrowserPanel#edit` directly.
  Undo/redo/copy/paste/delete are *not* exceptions — they are pushed like any other command, because
  a focused text field and the Prepare view both claim them. `_handleMenuAction` decides, and calls
  `bridge.edit(op)` (`CMD_EDIT`) when the browser's own editing should run. Chromium no-ops
  cut/paste on a read-only target, so read-only values are copy-only by construction;
  `edit-focus.js` drives the items' enabled state (Rule M-3) from text focus and the Prepare view.
  Confirmed on macOS: the Java-bound accelerators don't double-fire. win/linux: an edit shortcut on
  a focused text field is left to Chromium (`accelerators.js`'s `NATIVE_EDIT_IDS`); otherwise it runs
  the same `_handleMenuAction` dispatch.
- **About** — the `rbxslicer Design system`'s "About dialog.dc.html" specifies a standalone native
  window (its own title bar, traffic lights), not a page in the *main* app, so it's opened as its
  own `JDialog` shell (`AboutDialog`) rather than a page the main JS layer renders — even though
  that dialog's *content* is itself a second small embedded JCEF browser loading a static,
  Java-templated HTML resource, not Swing components (a Swing HTML-view bug — see
  `AboutDialog`'s class Javadoc — made that the simpler, more correct choice). Its `Action` calls
  `MainWindow.showAbout()` directly, as does macOS's application-menu About (`Desktop` about handler).
  The page is not involved and there is no bridge command for it.

### Rule M-2: Keyboard Accelerators Are Defined in Java; Off macOS the Page Delivers Them

Global keyboard shortcuts are defined only as Swing `KeyStroke`s on the shared `Action`s
`MenuBarFactory` builds (plus macOS's Window > Minimize, set on its `JMenuItem`) — no JS file carries a binding of its own. How a key press reaches them differs:
macOS's `JMenuBar` handles them, and elsewhere the page listens (the bar's own accelerators only
fire while Swing has focus, which the page rarely does).

**Why the page listens off macOS** (confirmed on Windows with JBR 25.0.3): `BrowserPanel`'s surface is a
heavyweight, windowed native widget (Rule J-1) that owns keyboard focus, so a key press on it never
reaches AWT — neither the `JRootPane` bindings nor an `AWTEventListener` sees it — and JBR's windowed
JCEF never calls a Java `CefKeyboardHandler#onPreKeyEvent` registered with `CefClient#addKeyboardHandler`,
although the page's own `keydown` fires normally. (Earlier text here claimed the opposite — that a JS
`keydown` is unreliable against this surface; it is the Java-side hooks that are.)

```java
int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx(); // Cmd on macOS, Ctrl elsewhere
action.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcutMask));
```

The `Action` becomes a `JMenuItem` on the `JMenuBar`, which registers its accelerator while Swing has
focus. Off macOS the handshake response also carries `accelerators` (`AppBridge#acceleratorsJson`:
`{id, key, ctrl, shift, alt, meta}` per `Action`; empty on macOS, which would otherwise double-fire).
`app-root.js` listens for `keydown` in the capture phase, matches it with `state/accelerators.js`, and runs
`_handleMenuAction(id)` — the same dispatch a menu click reaches. A press is left to Chromium when
the command is unavailable (`state/menu-availability.js#isEnabled`) or is a native editing shortcut (cut/copy/paste/
select all/undo/redo) on a focused text field. The accelerator hints the Swing menu shows ("Ctrl+N" next to
"New Project…") are display text only; the page binds the keys.

### Rule M-3: Menu State Reflects JS State

When JS state changes something that affects a menu item (e.g., "Save" should be enabled only when there are unsaved changes), JS notifies Java via the bridge:

```javascript
bridge.setMenuState({ 'project.slice': canSlice });
```

```java
// AppBridge#handleSetMenuState
SwingUtilities.invokeLater(() -> msg.path("state").properties()
    .forEach(e -> menuItems.get(e.getKey()).setEnabled(e.getValue().asBoolean(true))));
```

`menuItems` holds `Action`s, not `JMenuItem`s, precisely so this one enable/disable call works
unchanged on every platform: a `JMenuItem` built from an `Action` stays in sync with its
enabled state automatically, and a disabled `Action` simply won't fire from an accelerator
binding. JS already knows `canSlice` locally, since it's the one that decided to call
`setMenuState` in the first place.

Keep the `Action`s keyed by command id (`AppMenus#items`) so this handler can look one up by the same id the JS layer sends, rather than hardcoding a field reference per command.

**Scrims block the menus.** While the page shows a scrim (the slice progress modal's excepted: it
covers only the content area) it sends `setMenusBlocked`, and Java
disables every item of the menus in `AppMenus#blockable`, restoring each from its `Action`'s state
afterwards (and re-applying the block after any `setMenuState`). Never the `JMenu` itself: on macOS a
disabled menu followed by a native file dialog or an app switch leaves the whole menu bar dead. Edit
stays live (its items are what reach a dialog's text fields on macOS), as does macOS's Window menu.
Disabled items do not stop every route (the macOS application menu's Settings), so `app-root.js`
also ignores non-Edit menu actions while blocked.

---

## 9. Threading Rules

### Rule T-1: Swing/AWT UI Operations on the EDT Only

All Swing/AWT component and frame operations must be called on the Event Dispatch Thread. Use `SwingUtilities.invokeLater()` when calling from JCEF callbacks or background threads.

### Rule T-2: JCEF Callbacks Are Not on the EDT

`CefMessageRouter` `onQuery` callbacks do not arrive on the EDT. Never touch Swing/AWT components directly in an `onQuery` implementation. Always wrap in `SwingUtilities.invokeLater()`.

### Rule T-3: Long-Running Work on Background Threads

Business logic, file I/O, and network calls must run on a background thread (`ExecutorService`). Call back to the EDT only to dispatch results to the UI.

```java
ExecutorService.submit(() -> {
    String result = dataService.fetchData();  // background
    SwingUtilities.invokeLater(() ->
        bridge.pushStateUpdate(result)  // notifies JS, back on the EDT
    );
});
```

### Rule T-4: One Thread per Open Project

`ProjectManager` is only a registry. Every loaded `IProject` lives in a `ProjectSession`, which owns the single thread all work on that project runs on — edits, saves, mesh and preview reads. A bridge handler resolves the session on its own thread (never "whatever is active later"), then calls `session.call`/`runEdit`, blocking only on that one project. Never wait on a session while holding a lock a session task might need, and never call `PrinterPanelCoordinator` from a session task (its `synchronized` active-printer listeners wait on a session thread).

Slices are the exception to "work on the project's thread": they run on a bounded shared pool against a copy of the saved project, so the project's thread stays free. While a project slices, `runEdit` rejects with `IllegalStateException` (→ 409) at submit time. Two ZIP file systems on one `.rbxproj` must never be open at once with a writer among them — `rbxslicer-project`'s `ArchiveLocks` enforces this inside the archive reader/writer, so callers need no locking of their own.

---

## 10. Testing Rules

### Rule TE-1: Lit Components Are Unit-Tested in a Browser Context

Test Lit components with `@web/test-runner` (web-test-runner) running real components in a headless Chromium, not jsdom. Test rendering, property reactivity, and emitted events. jsdom does not implement Shadow DOM and custom elements faithfully enough.

### Rule TE-2: The Bridge Boundary Is Mockable on Both Sides

Rule B-5 (single `java-bridge.js` module) exists partly to make this possible. In UI tests, replace the bridge module with a mock that returns canned responses, so components are tested without a running JVM.

```javascript
// test setup — provide a fake before importing components,
// e.g. via an import map / @web/test-runner that maps
// 'bridge/java-bridge.js' to a stub module:
export const bridge = {
  openFile: async () => ({ path: '/tmp/test.dat' }),
  getAppState: async () => fakeState,
};
```

On the Java side, `AppBridge` command handlers take parsed input and a result callback, so they can be tested by invoking them with a fake `CefQueryCallback` that captures `success`/`failure` — no browser required.

### Rule TE-3: One End-to-End Smoke Test Through the Real Stack

Maintain at least one automated test that launches the real Swing + JCEF stack, waits for `onLoadEnd`, drives a round-trip bridge call, and asserts the result. This catches scheme-handler, packaging, and handshake regressions that unit tests on either side miss. Use the remote debugging port (dev only) plus a Chrome DevTools Protocol client, or AssertJ-Swing/FEST-Swing for driving the shell itself.

### Rule TE-4: Contract Tests Guard the Bridge Version

Add a test that fails when the Java `BridgeContract.VERSION` and the JavaScript `BRIDGE_VERSION` diverge without both being updated, and when command names in the two halves do not match. This operationalises Rule B-7.

Implemented as `BridgeContractTest` (`rbxslicer-ui/src/test/java/org/rbxslicer/browser/BridgeContractTest.java`): it reflects over `BridgeContract`'s own `public static final String CMD_*` fields — so a new command constant is picked up automatically, with no second list to maintain — reads `bridge-contract.js` off disk, and asserts both the version and the command-name sets match in both directions.

---

## 11. Localisation Rules

### Rule I-1: One Locale Source of Truth

The Swing/AWT shell (native menus, dialogs, tray) and the Lit UI both display text and must never disagree on language. Define the active locale once, on the Java side, and pass it to the UI at startup (as a query parameter on the load URL, or as the first pushed state). The UI does not independently decide its locale.

### Rule I-2: Translations Live With Their Layer, Keyed Consistently

Menu and dialog strings are resolved from Java `ResourceBundle`s; UI strings are resolved from the UI's own message catalogue (e.g. `@lit/localize`). Use a shared key namespace and, where a string appears in both layers, a shared key, so a translator sees one canonical entry.

### Rule I-3: Locale Changes Propagate Both Ways

When the user changes language in-app, the UI notifies Java via the bridge; Java updates the menus/dialogs and re-pushes the locale so both layers switch together. A restart-free language switch must update both layers or neither.

### Rule I-4: Respect OS Locale and Text Direction by Default

On first run, default to the OS locale (`Locale.getDefault()`). Set the document `dir` attribute for RTL languages; Lit and CSS logical properties handle the rest if the UI is authored with logical (not physical) CSS properties.

---

## 12. Persistence and Settings Rules

### Rule P-1: Java Owns All Persistence

The UI is stateless across restarts. All durable state — window geometry, last-opened documents, user preferences, recent files — is owned and written by Java. The UI requests it via the bridge on startup and sends changes back to be persisted.

### Rule P-2: Separate Window State, Preferences, and Application Data

- **Window geometry** (size, position, maximised, monitor) — persisted by the shell, restored before the frame is shown. Validate against current monitor layout so a window saved on a now-absent monitor is not restored off-screen.
- **User preferences** (theme, locale, toggles) — small key/values; the Java `Preferences` API or a settings file in the OS-appropriate config directory.
- **Application data** (documents, larger state) — files in the OS-appropriate data directory, not mixed with preferences.

### Rule P-3: Use OS-Appropriate Directories

Write to platform conventions, not the install directory or home root: `%APPDATA%`/`%LOCALAPPDATA%` on Windows, `~/Library/Application Support` on macOS, and `$XDG_CONFIG_HOME` / `$XDG_DATA_HOME` (with `~/.config`, `~/.local/share` fallbacks) on Linux.

### Rule P-4: Persistence Is Versioned and Migratable

Stamp a schema version into persisted settings/data. On load, migrate older versions forward. Never let a newer build silently corrupt or discard an older profile.

---

## 13. Display Scaling and Accessibility Rules

### Rule A-1: Verify Consistent Scaling Across Shell and Pane

Swing chrome and the JCEF pane can scale inconsistently on Windows and on mixed-DPI multi-monitor setups. Test on at least one HiDPI display and one mixed-DPI dual-monitor arrangement. Confirm JCEF reports the correct device scale factor and that dragging the window between monitors of different scale rescales the pane correctly.

### Rule A-2: Author the UI in Scalable Units

The Lit UI uses relative/logical CSS units (`rem`, `%`, `fr`, viewport units) rather than fixed pixels for layout, so OS scaling and user zoom behave predictably. Avoid hard-coded pixel dimensions for containers.

### Rule A-3: State an Accessibility Position Explicitly

Decide and document the target: at minimum, keyboard navigability and screen-reader support for primary workflows. Chromium exposes an accessibility tree, but it must be enabled and bridged to the OS accessibility APIs, and JCEF has known quirks here — validate with the actual OS screen reader (Narrator, VoiceOver, Orca) rather than assuming web ARIA alone suffices inside the embedded pane.

### Rule A-4: Author Components Accessibly

Lit components use semantic HTML, correct ARIA roles/states, visible focus indicators, and a managed focus order. Because Shadow DOM affects how assistive tech and focus traverse the tree, test focus movement across component boundaries, not just within a component.

---

## 14. Build and Deployment Rules

### Rule D-1: Frontend Build Output is Embedded in the JAR

The Vite production build output is placed in `src/main/resources/ui/`. The Maven/Gradle build runs `vite build` as a pre-compile step and includes the output in the JAR.

```xml
<!-- Maven: exec-maven-plugin runs vite build before compile -->
<execution>
  <id>build-ui</id>
  <phase>generate-resources</phase>
  <goals><goal>exec</goal></goals>
  <configuration>
    <workingDirectory>${project.basedir}/ui</workingDirectory>
    <executable>npm</executable>
    <arguments><argument>run</argument><argument>build</argument></arguments>
  </configuration>
</execution>
```

### Rule D-2: Development Mode Uses Vite Dev Server

During development, JCEF loads from the Vite dev server (`http://localhost:5173`) to get Hot Module Replacement. Enabled via the `-Ddev.ui.url` system property. Production builds always load from the JAR.

### Rule D-3: The Runtime Carries the JCEF Natives, Not the JAR

The app runs on JetBrains Runtime (JBR, `jbr_jcef` distribution) rather than stock OpenJDK — JCEF
natives ship inside that runtime image (`<jbr>/Contents/Frameworks/cef_server.app/...`), not
bundled into the application's own JAR/download cache. `me.friwi:jcefmaven` (which handled
downloading and bundling JCEF natives per platform when the app ran on stock OpenJDK) is no longer
a dependency of this module — see Rule J-3. This changes what "distributable" means for this app:
the JAR alone is not runnable; it needs a matching JBR alongside it, either as a system
install (documented in `../CLAUDE.md`, current dev setup) or packaged with it: the `rbxslicer`
distributable module runs `jpackage --runtime-image` on the standard `jbr_jcef` build as is
(`jbr_jcef` ships no `jmods`, so it cannot be `jlink`'d from — a trimmed runtime would need
`jbrsdk_jcef`). jpackage keeps only the runtime's `Contents/Home`, so that module copies JCEF's
`Contents/Frameworks` back in itself — see `../rbxslicer/CLAUDE.md`.

### Rule D-4: Vite Base Path Must Match the Asset Origin

Set `base: './'` in `vite.config.js` so all asset paths are relative. Absolute paths break when assets are served from the `app://ui/` custom scheme (Rule J-4).

```javascript
// vite.config.js
import { defineConfig } from 'vite';

export default defineConfig({
  base: './',
  build: {
    outDir: '../src/main/resources/ui',
    emptyOutDir: true,
  }
});
```

---

## 15. Security Rules

### Rule S-1: Disable Remote Content by Default

JCEF should not load arbitrary external URLs. Restrict the browser to local content and known internal origins. Intercept navigation requests:

```java
client.addRequestHandler(new CefRequestHandlerAdapter() {
    @Override
    public boolean onBeforeBrowse(CefBrowser browser, CefFrame frame,
                                   CefRequest request, boolean isRedirect) {
        String url = request.getURL();
        boolean isAllowed = url.startsWith("file://") ||
                            url.startsWith("http://localhost");
        return !isAllowed; // return true to CANCEL the navigation
    }
});
```

### Rule S-2: Sanitise All Data Passed to executeJavaScript

Never interpolate raw user input or file content directly into an `executeJavaScript` string. Always serialise via a JSON library:

```java
// WRONG
browser.executeJavaScript("setTitle('" + userInput + "')", ...);

// CORRECT
String json = gson.toJson(userInput);
browser.executeJavaScript("setTitle(" + json + ")", ...);
```

### Rule S-3: Bridge Commands Are an Allowlist

The `onQuery` handler must reject any unrecognised command with a failure response. There is no default pass-through.

### Rule S-4: DevTools Disabled in Production

```java
CefSettings settings = new CefSettings();
settings.remote_debugging_port = isDev ? 9222 : 0; // 0 = disabled
```

---

## 16. Decision Record

| Decision | Choice | Rationale |
|---|---|---|
| Shell toolkit | Swing/AWT (not JavaFX) | JCEF (stock `org.cef.*`) has a documented AWT/AppKit main-thread deadlock under JavaFX on macOS; the JavaFX-native CEFFX binding used to work around it was a locally-built SNAPSHOT with no upstream release cadence — a dead end. Swing/AWT is JCEF's native embedding target, the same shape IntelliJ uses |
| Browser embedding | JCEF (not a toolkit WebView control) | Full Chromium — modern CSS Grid, Flexbox, current JS. Toolkit-bundled WebViews are too outdated for modern HTML mockups |
| JCEF vs system WebView | JCEF | Consistent rendering across all platforms. System WebView version varies too much (especially Linux WebKitGTK) |
| Frontend framework | Lit 3.x | Native Web Components, Shadow DOM encapsulation, no virtual DOM, minimal runtime (~6KB). SSR not needed for desktop |
| Build tool | Vite | Fast HMR for embedded WebView dev workflow. Clean single-bundle production output |
| Bridge pattern | CefMessageRouter | Async Promise-based JS API. Single named function, JSON routing by command |
| JCEF mode | Windowed | Lower CPU cost than OSR; a real native surface via `getUIComponent()`. Requires `JPopupMenu.setDefaultLightWeightPopupEnabled(false)` and a heavyweight loading overlay (Rules J-1, J-9) to avoid lightweight Swing content painting behind it |
| State management | Lit Reactive Controllers | Sufficient for desktop app state. No need for Redux/Pinia/MobX overhead |
| Native menus | Swing `JMenuBar` | `apple.laf.useScreenMenuBar=true` gives a real screen menu bar on macOS; Win/Linux put the same bar in the Swing title bar strip (`TitleStrip`). One `Action`-keyed command vocabulary (`MenuBarFactory`), so `setMenuState`'s enable/disable API (Rule M-3) targets a single map on every platform; accelerators stay Java's (Rule M-2) |
| Asset loading | Custom `app://` scheme handler | `file://` inside a JAR is unreliable in JCEF. A custom scheme gives a stable, secure origin and a clean allowlist/CSP target |
| Persistence ownership | Java side only | Single source of durable state; UI stays stateless across restarts and testable without persistence |
| Runtime | JetBrains Runtime (JBR, `jbr_jcef`), not stock OpenJDK | JCEF ships as a system module bundled with JBR (no jcefmaven download/version-lag); JBR's `com.jetbrains:jbr-api` also gives access to JBR-only features unavailable on stock OpenJDK — `WindowDecorations`' full-bleed custom title bar (Rule J-10) — at the cost, when the move was made, of a two-major CEF downgrade (jcefmaven was on CEF 146; JBR 25.0.3 bundled CEF 144; the pinned JBR 25.0.5.1 bundles CEF 150) and losing jlink-ability (`jbr_jcef` ships no `jmods` — see Rule D-3) |
| Live-resize repaint gap (macOS) | Accepted, not worked around | Windowed CEF doesn't repaint at intermediate sizes during a macOS live-resize drag — a confirmed upstream defect with no fix (Rule J-11). A freeze-frame overlay was built and tried on real hardware; the swap itself read as worse than the pop it hid, so it was reverted. The real fix is OSR, which Rule J-1 already rejects for this app |

---

## 17. Constraints and Known Limitations

- **Single window only.** JCEF windowed mode does not support pop-out browser windows. Multi-window scenarios require additional Swing frames with separate JCEF instances, which adds complexity.
- **Heavyweight/lightweight mixing.** The windowed browser surface is a heavyweight AWT component; ordinary lightweight Swing popups (menus, tooltips, combo-box dropdowns) painted in the same window draw *behind* it unless `JPopupMenu.setDefaultLightWeightPopupEnabled(false)` is set and overlays (Rule J-9) are heavyweight windows. Set this once, in `App.main`, before any menu or dialog is shown.
- **Linux system tray.** GNOME 3.26+ removed system tray support; `java.awt.SystemTray.isSupported()` returns `false` there without a shell extension. Guard on it rather than assuming a tray icon always installs.
- **JCEF native size.** The JCEF distribution adds ~150–200MB to the application. This is a known trade-off accepted in favour of rendering consistency.
- **macOS threading — do NOT use `-XstartOnFirstThread`.** AWT manages the AppKit/NSApplication main run loop internally on macOS. Adding `-XstartOnFirstThread` prevents the AWT event loop from starting (window never shows). `CefApp.startup()`/`getInstance()` must run before any Swing/AWT window is created (see Rule J-3); do not call `CefApp.startup()` before `JCefAppConfig.getInstance()` has had a chance to configure the app handler — the ordering in Rule J-3's code sample is required. On JBR the `--add-opens` flags stock OpenJDK + jcefmaven needed for `org.cef.browser.mac.CefBrowserWindowMac`'s reflective reach into `sun.awt`/`sun.lwawt`/`sun.lwawt.macosx` are unnecessary — JBR's own `jcef` module has that access as a built-in qualified export (confirmed by removing them and running the app).
- **Bare, unsigned `java` process — the sandbox and code-signing gaps are real, not just noise.** Running as plain `java` on the classpath (not inside a signed `.app` bundle) has two visible symptoms: the browser process needs `--no-sandbox` to avoid a startup crash (Rule J-3), and Chromium logs `ProcessIsSignedAndFulfillsRequirement: ... Code=-67030` on every run — harmless today, but both should be revisited once the app ships as a jpackaged, code-signed `.app` (Rule D-3) rather than assumed away.
- **CEF version.** JBR bundles its own JCEF fork rather than tracking upstream `jcefmaven` releases directly — confirm the current bundled CEF/Chromium version (`Chromium Embedded Framework.framework`'s `Info.plist` `CFBundleShortVersionString`, or `JCefAppConfig.getVersionDetails()`) whenever the JBR version pin changes, rather than assuming it matches whatever `jcefmaven` last had.
- **Render process is a separate subprocess.** It can crash independently of the JVM, leaving a blank pane while the app appears healthy. Rule J-6 mandates crash detection and reload; treat a blank pane as a recoverable error state, not an impossible one.
- **Startup latency.** JCEF init and first paint are not instant (hundreds of ms to seconds). The loading state in Rule J-9 is required, not optional, for acceptable perceived startup.
- **Multi-monitor / mixed-DPI.** Scaling consistency between the Swing chrome and the JCEF pane must be verified on real hardware (Rule A-1); it cannot be assumed correct.
- **Clicks in the full-bleed title strip never reach the page.** JBR's `AWTWindowDragView` takes them; native drag/double-click work across the strip, and a page control there must report itself as a hotspot (Rule J-10).
- **No `jlink` from `jbr_jcef`.** That distribution ships no `jmods`; a future custom runtime image needs `jbrsdk_jcef` instead (see Rule D-3).
- **Windowed CEF doesn't repaint mid-resize on macOS — unfixed upstream, and accepted as-is.** See Rule J-11 — [java-cef#447](https://github.com/chromiumembedded/java-cef/issues/447), no known fix. A freeze-frame overlay was tried and reverted (looked worse than the defect); resizing just looks bad mid-drag and corrects itself at drag end.
