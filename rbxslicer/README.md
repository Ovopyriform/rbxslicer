# rbxslicer

The distributable. Builds the whole product and packages it with `jpackage` into an application and
an installer for the host OS: `rbxslicer-ui`, the CuraEngine and STEP helper natives, and the bundled
JetBrains Runtime. The installer registers rbxslicer's six file types with the application.

This module is also the build entry point for the whole product. Its reactor includes
`rbxslicer-build` (every library and `rbxslicer-ui`), `rbxslicer-curaengine`, `rbxslicer-occt` and
`rbxslicer-jvm`, and builds them in the right order. See [CLAUDE.md](CLAUDE.md) for design notes.

Each OS's installer is built on that OS.

| Host | App image | Installer (default; `-Dpackage.type=` to change) |
|---|---|---|
| macOS | `rbxslicer.app` | `.dmg` (`pkg` possible) |
| Windows | `rbxslicer\` | `.msi` (`exe` possible) |
| Linux | `rbxslicer/` | `.deb` (`rpm` possible) |

## Build process

`mvn install` runs these steps:

1. Builds and tests every module in the reactor, including CuraEngine, the STEP helper and the
   runtime.
2. Collects `rbxslicer-ui`, its runtime classpath, and the CuraEngine and STEP helper natives jars.
3. Builds the app image with `jpackage`, using the bundled JetBrains Runtime as the runtime image.
   On macOS it then restores the runtime's JCEF frameworks, which `jpackage` drops, and re-signs
   the app.
4. Builds the installer from the app image.
5. Verifies the result: both natives jars are present and the runtime reports a JetBrains Runtime
   version. On macOS it also checks that JCEF is present, the signature verifies, and all six file
   types are associated with their icons.

## Build environment

Everything each module needs, so set these up first:

| Module | Needs | Setup |
|---|---|---|
| `rbxslicer-ui` | JDK 25, Maven 3.9.0+, Node.js 22.12+, npm, the JetBrains Runtime toolchain ([one command](../rbxslicer-jvm/README.md#setting-up-the-development-jdk)) | [rbxslicer-ui/README.md](../rbxslicer-ui/README.md) |
| `rbxslicer-curaengine` | Conan 2, CMake, Ninja, a C++20 toolchain, Git | [rbxslicer-curaengine/README.md](../rbxslicer-curaengine/README.md) |
| `rbxslicer-occt` | Conan 2, CMake, Ninja, a C++17 toolchain, Python 3.10+ | [rbxslicer-occt/README.md](../rbxslicer-occt/README.md) |
| `rbxslicer-jvm` | Network access on the first build | [rbxslicer-jvm/README.md](../rbxslicer-jvm/README.md) |

The installer step also needs, per OS:

| OS | Needs |
|---|---|
| macOS | `codesign` (Xcode Command Line Tools) and a logged-in desktop session (the `.dmg` step scripts Finder) |
| Windows | WiX 3 on `PATH` |
| Linux | `fakeroot` |

## Building

```bash
cd rbxslicer
mvn install -Dcuraengine.skipBuild=true                        # reuse an existing CuraEngine build
mvn install -Dcuraengine.skipBuild=true -Docct.skipBuild=true  # ...and an existing STEP helper build
mvn clean install                                              # everything from scratch
```

`clean` here cleans every module, including `rbxslicer-curaengine`'s build output, so the next build
recompiles CuraEngine (30-60 minutes cold) and `-Dcuraengine.skipBuild=true` no longer helps. To
rebuild only the package, use `-pl .`:

```bash
mvn -pl . clean install                  # package only, against what is already in ~/.m2 (~30 s)
mvn -pl . install -Dpackage.type=pkg     # a different installer type
mvn exec:exec@package-installer          # rerun one step: package-app-image, package-installer or package-verify
```

## Output

| Path | Contents |
|---|---|
| `target/package/image/` | The application |
| `target/package/installer/rbxslicer-installer.<type>` | The installer |

`mvn install` also places the installer in `~/.m2`, classified by platform (for example
`osx-aarch64`).

### Properties

| Property | Default | Notes |
|---|---|---|
| `package.type` | per OS, above | |
| `jpackage.executable` | the Maven JDK's own | |
| `mac.sign.identity` | empty (ad hoc) | "Developer ID Application: …" identity for the app and `.dmg`, see Signing |
| `mac.installer.identity` | empty | "Developer ID Installer: …" identity, for `-Dpackage.type=pkg` |
| `mac.notary.profile` | empty (no notarization) | `notarytool` keychain profile name, see Signing |
| `win.upgrade.uuid` | fixed | Do not change once an installer has shipped: it lets a later MSI upgrade in place |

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
./release.sh                     # 1.0-SNAPSHOT -> release 1.0, tag rbxslicer-1.0, then 1.1-SNAPSHOT
./release.sh 2.0 2.1-SNAPSHOT    # explicit release and next version
git push origin <branch> rbxslicer-<version>   # the script prints this; it never pushes
```

`release.sh` needs a clean working tree and an unused tag. It sets every module to the release
version, builds and tests the library reactor, commits and tags `rbxslicer-<version>`, then moves to
the next `-SNAPSHOT` and commits again. If anything fails before the release commit, the POMs are
restored and nothing is committed or tagged.

- Release versions must have one to three numeric parts, as `jpackage` requires.
- The script does not build the installer. Check out the tag and run
  `mvn install -Dcuraengine.skipBuild=true` here to produce it.
- `rbxslicer-curaengine`, `rbxslicer-occt` and `rbxslicer-jvm` keep their pinned upstream versions.

## Known gaps

- Linux packaging has not been run.
- Slicing from the packaged app has not been tested.
- macOS signing and notarization have not been run with a real Developer ID certificate.
- The unsigned `.dmg` has no `Applications` shortcut: drag `rbxslicer.app` to `/Applications` in Finder.
- No universal (arm64 + x86_64) macOS package yet.

See [CLAUDE.md](CLAUDE.md) ("Verified, and not") for the full list.
