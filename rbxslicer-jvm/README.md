# rbxslicer-jvm

Packages the Java runtime that rbxslicer runs on:
[JetBrains Runtime](https://github.com/JetBrains/JetBrainsRuntime) (JBR) `jbr_jcef` 25.0.5.1,
build `b635.117`. JBR includes JCEF (embedded Chromium), which `rbxslicer-ui` needs, so stock
OpenJDK or Temurin will not work.

The module downloads JetBrains' standard builds. No JVM source is compiled.

It has two jobs:

- `mvn install` packages the runtime (`jbr_jcef`) that the `rbxslicer` module bundles into the
  installer;
- `mvn exec:exec@jbrsdk` installs the matching SDK (`jbrsdk_jcef`) as the `jetbrains`/`25` Maven
  toolchain that `rbxslicer-ui` builds and runs on (see
  [Setting up the development JDK](#setting-up-the-development-jdk)).

The module is not part of the `rbxslicer-build` reactor, because it downloads several hundred MB.
See [CLAUDE.md](CLAUDE.md) for design notes.

## Build process

`mvn install` runs these steps:

1. Downloads the JBR tarball for the host platform into `~/.cache/rbxslicer/jbr`. A cached
   tarball is reused, so `mvn clean` does not cause another download.
2. Checks the tarball against the sha512 pinned in `src/build/resources/jbr-checksums.properties`.
   The check runs every time the tarball is used. A missing or wrong checksum fails the build.
3. Extracts the runtime into `target/jvm/dist/jbr`, unchanged. JetBrains' own signature and layout
   are kept.
4. Packages it as a `jbr-<classifier>` tarball.
5. Verifies the runtime: on macOS `codesign --verify --deep --strict`, then
   `java -XshowSettings:properties -version`, which must report the expected JBR version and build,
   with no CDS warnings.

Only the host platform is built. Each OS's runtime is built on that OS.

## Build environment

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 | Runs the build script; `java -version` and `mvn -version` must both report 25. Any vendor |
| Maven | 3.9.0+ | |
| `tar` | any | |
| Network | | Access to `cache-redirector.jetbrains.com` on the first build |
| Disk space | 1 GB free | Download cache plus `target/`; about twice that for a universal build |

On macOS, `codesign` is also needed (Xcode Command Line Tools: `xcode-select --install`).

## Building

```bash
cd rbxslicer-jvm
mvn clean install
```

To rerun a single step against an earlier build:

```bash
mvn exec:exec@jvm-verify      # or jvm-download, jvm-assemble, jvm-package
```

The installed artifacts need the parent POM in the local repository too:

```bash
cd ../rbxslicer-build
mvn -N install
```

## Output

| Path | Contents |
|---|---|
| `target/jvm/dist/jbr/` | The runtime |
| `target/jvm/rbxslicer-jvm-25.0.5.1-b635.117-jbr.tar.gz` | The same runtime as a tarball, with a top-level `jbr/` folder |

`mvn install` places the tarball in `~/.m2` as
`org/rbxslicer/rbxslicer-jvm/25.0.5.1-b635.117/rbxslicer-jvm-25.0.5.1-b635.117-jbr-<classifier>.tar.gz`.

`<classifier>` is `osx-aarch64`, `osx-x64`, `osx-universal`, `linux-x64`, `linux-aarch64` or
`windows-x64`.

The location of `java.home` inside `jbr/` depends on the OS:

| OS | `java.home` |
|---|---|
| macOS | `jbr/Contents/Home` |
| macOS, universal build | `jbr/Contents/Home` on Apple silicon, `jbr/Contents/Home-x64` on Intel |
| Linux, Windows | `jbr` |

## Setting up the development JDK

`rbxslicer-ui` compiles and runs on JBR. Its `pom.xml` requires a Maven toolchain with vendor
`jetbrains` and version `25`, looked up in `~/.m2/toolchains.xml` (on Windows,
`%USERPROFILE%\.m2\toolchains.xml`). One command installs it:

```bash
cd rbxslicer-jvm
mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true
```

This needs only JDK 25 and Maven (see [Build environment](#build-environment)), not a toolchain,
and works the same on macOS, Windows and Linux. It:

1. Downloads `jbrsdk_jcef` for the host platform, at the same version and build as the runtime
   (`25.0.5.1-b635.117`), into `~/.cache/rbxslicer/jbr`. A cached download is reused.
2. Checks it against the sha512 pinned in `src/build/resources/jbr-checksums.properties`.
3. Extracts it to `~/.rbxslicer/jdks/jbrsdk_jcef-25.0.5.1-<platform>-b635.117/`. An existing install
   is reused, never overwritten.
4. Checks that the SDK runs, reports the pinned JBR version and contains the `jcef` and
   `jdk.compiler` modules.
5. Prints the toolchain entry, and says whether `toolchains.xml` already uses it.
6. With `-Djbrsdk.writeToolchain=true`, makes `toolchains.xml` use it: creates the file if it does
   not exist, points an existing `jetbrains`/`25` entry's `jdkHome` at the SDK, or adds an entry.
   Other entries, comments and formatting are kept, and the previous file is saved as
   `toolchains.xml.bak`. A file that is not valid XML is left unchanged and the command fails.

Without `-Djbrsdk.writeToolchain=true` the file is never changed; copy the printed entry in by
hand if you prefer. `jdkHome` is the SDK's `java.home`: `.../Contents/Home` on macOS, the install
folder itself on Windows and Linux.

Then rebuild `rbxslicer-ui`. The build records the toolchain's home in `target/jbr.home`, and
`mvn exec:exec` launches that JDK, so it must be rebuilt after the toolchain changes:

```bash
cd ../rbxslicer-ui
mvn clean install
```

Options:

| Property | Default | |
|---|---|---|
| `jbrsdk.writeToolchain` | `false` | `true` creates or updates the toolchain entry |
| `jbrsdk.installDir` | `~/.rbxslicer/jdks` | Where the SDK is extracted. Must be permanent: the toolchain points into it |
| `jbrsdk.toolchainsFile` | `~/.m2/toolchains.xml` | The toolchains file to check or update |

When the JBR version in this module changes, run the command again: it installs the new SDK beside
the old one and, with `-Djbrsdk.writeToolchain=true`, moves the toolchain entry to it. The old
install can then be deleted.

## macOS

### Universal runtime (arm64 + x86_64) [Experimental]

```bash
mvn clean install -Djvm.universal=true
```

This downloads both the `osx-aarch64` and `osx-x64` builds and merges them with `lipo` into one
runtime, classifier `osx-universal`. It needs `lipo` (Xcode Command Line Tools). The flag is
ignored on other operating systems.

- The merge invalidates JetBrains' signatures, so the runtime is re-signed ad hoc.
- The class image (`lib/modules`) is specific to each architecture, so the runtime has two
  `java.home` folders: `Contents/Home` for arm64 and `Contents/Home-x64` for x86_64. See
  [CLAUDE.md](CLAUDE.md) for why.
- On Apple silicon, install Rosetta so that verification can run the x86_64 runtime:

  ```bash
  softwareupdate --install-rosetta --agree-to-license
  ```

  Without Rosetta the build prints `WARNING: x86_64 slice NOT runtime-verified`.
- The x86_64 runtime has only been run under Rosetta, never on an Intel Mac.
- The `rbxslicer` packaging module does not use the universal runtime yet.

The universal runtime is not a development JDK: `rbxslicer-ui`'s toolchain comes from
[`mvn exec:exec@jbrsdk`](#setting-up-the-development-jdk).
