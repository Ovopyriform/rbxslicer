# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer`.

## What This Is

The distributable. Packages `rbxslicer-ui`, the `rbxslicer-curaengine` and `rbxslicer-occt` natives and the
`rbxslicer-jvm` runtime (JetBrains Runtime, JCEF built in) into an installable application for the
**host OS** with `jpackage`, and associates rbxslicer's file types with it, with the design's icons.
Each OS's installer is produced on that OS.

| Host | App image | Installer (default, `-Dpackage.type=` to change) |
|---|---|---|
| macOS | `rbxslicer.app` | `.dmg` (`pkg` possible) |
| Windows | `rbxslicer\` | `.msi`, per-machine (needs WiX 3, or WiX 4+ set up as below; `exe` possible) |
| Linux | `rbxslicer/` | `.deb` (needs `fakeroot`; `rpm` possible) |

It is also the **build entry point for the whole product**: it aggregates `rbxslicer-build` (all
eleven libraries + `rbxslicer-ui`), `rbxslicer-curaengine`, `rbxslicer-occt` and `rbxslicer-jvm`, so the reactor
orders everything (`curaengine` before `workflow`, `jvm` and this module last). That replaces the
"build `rbxslicer-curaengine` standalone first" step and its stale-install trap (root `CLAUDE.md`).
Not in `rbxslicer-build`'s `<modules>` — it would be its own aggregator's child.

## Build Commands

```bash
cd rbxslicer
mvn install -Dcuraengine.skipBuild=true  # whole product, reusing an existing CuraEngine build
mvn install -Dcuraengine.skipBuild=true -Docct.skipBuild=true  # ...and an existing step2mesh build
mvn clean install                        # whole product from scratch — see the warning below
mvn -pl . clean install                  # package only, against what is already in ~/.m2 (~30 s)
mvn -pl . install -Dpackage.type=pkg     # a different installer type
mvn exec:exec@package-installer          # rerun one phase (package-app-image | package-installer | package-verify)
```

**`clean` at the aggregator cleans every module**, including `rbxslicer-curaengine`'s `target/dist`,
so the next build recompiles CuraEngine (Conan, 30-60 min cold) and `-Dcuraengine.skipBuild=true`
can no longer help. To iterate on packaging use `-pl .`.

Output: `target/package/image/` (the app), `target/package/installer/rbxslicer-installer.<type>`
(attached to the build with classifier `<jvm.classifier>`, e.g. `osx-aarch64`).

Properties (`pom.xml`): `jpackage.executable` (default the Maven JDK's own), `package.type`,
`mac.sign.identity` / `mac.installer.identity` / `mac.notary.profile` (empty = ad hoc, not notarized; see "Signing"), `win.upgrade.uuid` (fixed — do not change once an installer
has shipped, it is what makes a later MSI upgrade in place).

### WiX on Windows

WiX 4+ needs the two extensions jpackage passes with `-ext`; WiX 7 also refuses every command until
its Open Source Maintenance Fee EULA is accepted (a licensing decision for whoever builds). Once:

```bash
wix eula accept wix7                                   # WiX 7+ only
wix extension add -g WixToolset.Util.wixext/7.0.1      # version = your WiX version
wix extension add -g WixToolset.UI.wixext/7.0.1
```

The `installer` phase checks `wix extension list -g` first and fails with these commands.

## Signing (macOS)

```bash
security find-identity -v                 # names of the identities in your keychain
mvn -pl . clean install -Dmac.sign.identity="Developer ID Application: NAME (TEAMID)"   # signed .app + .dmg
mvn -pl . clean install -Dpackage.type=pkg \
    -Dmac.sign.identity="Developer ID Application: NAME (TEAMID)" \
    -Dmac.installer.identity="Developer ID Installer: NAME (TEAMID)"                    # signed .pkg
mvn -pl . clean install -Dmac.sign.identity=-                                           # rehearsal, no certificate
```

Without notarization Gatekeeper still blocks a downloaded build on another machine. To notarize,
save credentials once (it prompts for an app-specific password from account.apple.com), then name
the profile:

```bash
xcrun notarytool store-credentials rbxslicer --apple-id APPLE_ID --team-id TEAMID
mvn -pl . clean install -Dmac.sign.identity="Developer ID Application: NAME (TEAMID)" \
    -Dmac.notary.profile=rbxslicer
```

The build waits for Apple, then staples the ticket to the `.dmg` / `.pkg` (the app inside is not
stapled separately, so its first launch checks online).

## Cutting a release

```bash
cd rbxslicer
./release.sh                 # 1.0-SNAPSHOT -> release 1.0, tag rbxslicer-1.0, then 1.1-SNAPSHOT
./release.sh 2.0 2.1-SNAPSHOT   # explicit release / next version
git push origin <branch> rbxslicer-<version>   # the script prints this; it never pushes
```

`release.sh` requires a clean working tree and an unused tag, then: sets every module to the release
version (`mvn versions:set` from `rbxslicer/`, so the whole reactor is reached), runs
`mvn -f rbxslicer-build/pom.xml clean install` (every library's tests plus `rbxslicer-ui`), commits
`Release rbxslicer <v>`, tags `rbxslicer-<v>` (prefixed because this repo also holds openautomaker),
sets the next `-SNAPSHOT` and commits `Prepare rbxslicer <next>`. If anything fails before the release
commit, the POMs are restored and nothing is committed or tagged.

- Release versions must be 1-3 numeric parts (`BuildPackage.appVersion()` hands them to jpackage).
- `rbxslicer-curaengine`, `rbxslicer-occt` and `rbxslicer-jvm` keep their pinned upstream versions; only their `<parent>`
  moves. The script fails if either pinned version changes.
- The gate is the library reactor only. It does **not** build the installer: after tagging, run
  `mvn install -Dcuraengine.skipBuild=true` from here (checkout of the tag) to produce it.
- Needs `rbxslicer-curaengine` already installed (`rbxslicer-occt` only for `-Pnative` runs and packaging), the JBR toolchain (`cd rbxslicer-jvm && mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true`) and npm (as for `rbxslicer-ui`).
- `rbxslicer-ui/ui/src/components/settings-mode.js` hardcodes `APP_VERSION`; it is not updated by the
  script (the About dialog reads the real version from `BuildInfo`).

## How It Works

`src/build/java/BuildPackage.java` is a Java 25 single-file-source orchestrator (same shape as
`BuildJvm` / `BuildCuraEngine`), configured by `-Dpkg.*` and run once per phase by
`exec-maven-plugin`:

1. **`prepare-package`** (maven-dependency-plugin): `rbxslicer-ui` + its whole runtime classpath +
   the CuraEngine and step2mesh natives jars → `target/package/input/`; the JBR tarball → `target/package/jbr.tar.gz`.
2. **`app-image`**: system `tar` unpacks the JBR (relative paths — a GNU tar reads `C:` as a host);
   `jpackage --type app-image --runtime-image <jbr> --main-jar rbxslicer-ui-<ver>.jar --main-class
   org.rbxslicer.App` (classpath mode, the way `rbxslicer-ui` runs; same JVM flags as its
   `exec:exec`). On Windows the launcher is then made writable: jpackage writes it read-only, which
   breaks the next `mvn clean`.
3. **macOS fix-up** (see below), then re-sign.
4. **`installer`**: `jpackage --type <type> --app-image …`, except the macOS `.dmg` (see "DMG
   layout") and a signed `.pkg` (see below).
   One `--file-associations` properties file is generated per type and passed to `app-image` on
   macOS, to `installer` elsewhere (where jpackage takes them). Icon paths use `/` — `\` is an escape
   in a `.properties` file. Windows also sets `--vendor` and `--win-menu-group` (default "Unknown").
5. **`verify`** (fails loud): the CuraEngine and step2mesh natives jars are in the app; the runtime reports a JBR
   version; on Windows the launcher and the JCEF binaries in `runtime\bin` are present; on macOS JCEF is present, `codesign --verify --deep --strict` passes, and `Info.plist`
   associates all six types and each has its icon; the `.dmg`, mounted, holds the app, the
   `Applications` link and the window layout.

**Why `--runtime-image` of the JBR as is, not jlink:** `jbr_jcef` ships no `jmods`, so it cannot be
`jlink`ed from. jpackage copies the runtime image as given.

**The macOS fix-up — the non-obvious part.** jpackage's `--runtime-image` keeps only the JDK
bundle's `Contents/Home`; JBR's JCEF (Chromium and its helper apps, ~300 MB) lives beside it in
`Contents/Frameworks` and is found relative to `java.home`. Confirmed by running jpackage on the
JBR: the resulting app has **no** `Frameworks`, and the browser could not start. `BuildPackage`
copies it back into `Contents/runtime/Contents/Frameworks` (`ditto`, which keeps symlinks, modes and
extended attributes) and then re-signs the whole app (`codesign --force --deep
--preserve-metadata=entitlements`), because adding it broke the seal jpackage made. `verify` fails if
it is missing.

**Signing** (`mac.sign.identity` set) replaces the ad hoc re-sign. `signApp` signs inside out with the
hardened runtime (loose Mach-O, nested bundles deepest first, the app) rather than `--deep`. The app
gets `src/packaging/macos/entitlements.plist`; JBR's Frameworks keep JetBrains' helper entitlements,
which leave library validation **on**, so they need one Team ID across the app. An ad hoc rehearsal
(`-`) has none and gives them ours instead: with JetBrains' the GPU/network helpers crash-loop on
`libcef_sandbox.dylib` ("different Team IDs"). The installer is then **not** built by jpackage, which
re-signs its copy of the app ad hoc (seen for both `dmg` and `pkg`): `hdiutil` makes the `.dmg`,
`pkgbuild` the `.pkg` (non-relocatable).
`verify` checks the app **inside** the installer. Natives inside jars (CuraEngine, step2mesh,
jSerialComm) are signed in place before the app is sealed, as notarization checks them.

**32-bit natives** (`OSX/x86` in jSerialComm's jar) are removed from every macOS app image: nothing
can run them, and notarization would still inspect them. `verify` checks.

**CuraEngine** reaches the app as `rbxslicer-curaengine`'s `natives-<classifier>` jar **on the
application classpath** — `CuraEngineDistribution` only discovers a distribution on the classpath
(`-Dcuraengine.home` alone is not enough for `WorkflowInjectFactory`) — exactly what `rbxslicer-ui`'s
`-Pnative` does in development. It is extracted to `~/.rbxslicer/curaengine` on the first slice. The
app needed no change for this.

## DMG layout

Every macOS `.dmg`, signed or not, is packed by `BuildPackage.macDmg` with `hdiutil`: the app, an
`Applications` link, `.background/background.tiff`, `.DS_Store` (window size, icon positions,
background) and the volume icon. **Not jpackage:** its default script lays the window out by scripting
Finder, and without Automation permission that fails (`-1743`) while jpackage still exits 0, leaving a
`.dmg` with no link and no background.

Source and generated files are in `src/packaging/macos/dmg/`, committed, **not rebuilt by Maven**:

```bash
cd rbxslicer-ui/ui && node scripts/render-app-icons.mjs --dmg      # background.svg -> background.tiff
../../rbxslicer/src/packaging/macos/dmg/make-dmg-layout.sh        # -> DS_Store (scripts Finder)
```

Run the second only when the window size, icon positions, background file name, volume name or app
name change; it needs Finder Automation permission for the terminal. The file is `DS_Store` (no dot)
because the root `.gitignore` excludes `.DS_Store`.

## File Types

Generated into `jpackage --file-associations` from `BuildPackage.FILE_TYPES` (one table; keep
`rbxslicer-ui`'s `UNSUPPORTED_FILE_KINDS` in `app-root.js` in step with it):

| Extension | Description | macOS role | What opening it does |
|---|---|---|---|
| `.rbxproj` | rbxslicer project | Editor | opens as a project on the active printer (`CMD_OPEN_PROJECT` with `path`) |
| `.rbxmlib` | rbxslicer model library | Editor | opens as a model library (`CMD_OPEN_LIBRARY` with `path`) |
| `.rbxmaterial` | rbxslicer material | Viewer | a notice: not importable yet |
| `.rbxprinthead` | rbxslicer print head definition | Viewer | a notice: not importable yet |
| `.rbxprintprofile` | rbxslicer print profile | Viewer | a notice: not importable yet |
| `.rbxprinter` | rbxslicer printer definition | Viewer | a notice: not importable yet |

All six are `LSHandlerRank=Owner`; jpackage derives the UTIs `org.rbxslicer.<ext>` and exports them
with `UTTypeConformsTo public.data` and the icon. `.stl`/`.obj`/`.step`/`.stp`/`.gcode` are deliberately **not**
associated — generic formats the app does not own.

How the app receives a file is in `rbxslicer-ui/CLAUDE.md` ("Files the OS asks the app to open"):
macOS open-file event, Windows/Linux launch argument, and Windows/Linux single-instance forwarding.

## Icons

Source of truth: `src/packaging/icons/svg/` — the design's `assets/brand/icon-*.svg` and
`assets/filetypes/<ext>-{256,32}.svg` (from the `rbxslicer Design system`; its C2PA provenance block
is dropped). One deliberate divergence from the design: the glyph in the three large app-icon SVGs
(`icon-macos-1024`, `icon-windows-256`, `icon-linux-512`) is 1.5x the design's size — keep it when
re-copying. Generated, committed, **not rebuilt by Maven**:
`src/packaging/icons/{macos/*.icns, windows/*.ico, linux/*.png}`, for `rbxslicer` and the six types.

```bash
cd rbxslicer-ui/ui && node scripts/render-app-icons.mjs   # .icns needs macOS (iconutil); .ico/.png anywhere
```

Per the design: the `-32` (glyph only) cut is used at rendered sizes ≤ 32 and the `-256` cut (mark +
badge) above; the Windows app icon uses `icon-windows-16` for its 16px entry. `.icns` is 16-512 @1x/@2x,
`.ico` is PNG-embedded at 16/24/32/48/64/128/256, Linux is one PNG (512 app / 256 types) — jpackage
takes no SVG/hicolor set.

## Verified, and not

Verified 2026-10-31 on macOS aarch64 (Apple silicon, Rosetta present), `-pl .` build against installed artifacts:

- `mvn -pl . clean verify` — app image + `.dmg` (265 MB) + `verify` pass, ~30 s.
- The packaged app launched both directly and through Launch Services: `CefApp → INITIALIZED`, bridge
  handshake OK. `open -a rbxslicer.app <files>` with the app closed and with it running: files
  arrived in order, a `.rbxproj` reached Java's real open flow (an invalid one was refused with the
  proper error), a `.rbxmaterial` produced the notice route; no second process.
- macOS resolves all six extensions to `org.rbxslicer.<ext>` with `rbxslicer.app` as the handler,
  and draws the design's six file-type icons for them (asked of `NSWorkspace`, not read from the plist).
- The `.dmg` mounts and holds a `rbxslicer.app` that passes `codesign --verify --deep --strict` with JCEF
  present.
- 2026-12-19: the `hdiutil` `.dmg` (unsigned and `-Dmac.sign.identity=-`) and the ad hoc signed `.pkg`
  pass `verify`. The unsigned `.dmg` was rebuilt with the committed `DS_Store` (`hdiutil` silently drops an
  invalid one).
- The full reactor, `mvn install -Dcuraengine.skipBuild=true` from this directory: all 15 modules
  SUCCESS (every module's tests green, none skipped), ending in this module's `verify`.

Verified 2026-12-20 on Windows 10 x86_64 (WiX 7.0.1):

- `mvn install -Docct.skipBuild=true` (resumed at `rbxslicer-curaengine`) — app image + per-machine
  `.msi` (278 MB) + `verify` pass, CuraEngine 5.14.1 and JBR 25.0.5.1-b635.117.
- The app image's `rbxslicer.exe` reached `CefApp → INITIALIZED` and the bridge handshake.
- The `.msi`'s `Registry` table has an open command and an icon for all six extensions.
- The `.msi` was then installed by hand and reported working as expected.

**Not verified:**

- **A later `.msi` upgrading in place** on Windows. The `.msi` is unsigned.
- **Linux entirely** — the branches follow jpackage's documented behaviour (and
  `SingleInstance` is unit-tested in one JVM only) but have not been run. `fakeroot` untested.
- **A slice from the packaged app** (the natives jar is present and checked, not exercised).
- **Launching from `/Applications` after a drag-install**, and Gatekeeper on another machine.
- **The `.dmg` window in both light and dark appearance** — it was looked at and accepted on 2026-12-19,
  without recording which; `verify` checks the files are in the image, not the look.
- **Signing with a real Developer ID certificate and notarization** (no identity on the build
  machine; `notarize` has never run). Verified 2026-12-19 with `-Dmac.sign.identity=-` only: `.dmg`
  and `.pkg` pass `verify`, and the hardened app starts (CEF initialized, bridge handshake, jSerialComm
  native loaded). A slice under the hardened runtime was not run.
- **Whether `App`'s `--no-sandbox` is still needed** now that the helpers are inside a bundle — left
  on; untested without it (the app is only ad hoc signed).
- **A from-scratch `mvn clean install`** — it recompiles CuraEngine (Conan); only the `skipBuild`
  path above was run.

**Not supported yet — universal macOS** (`rbxslicer-jvm`'s `-Djvm.universal=true`): jpackage's launcher
always starts `Contents/Home`, but that runtime keeps its x86_64 view in `Home-x64`, so a launcher
that picks the view by CPU is needed first. No profile here selects `osx-universal`.
