# rbxslicer-jvm

Packages the Java runtime that rbxslicer runs on:
[JetBrains Runtime](https://github.com/JetBrains/JetBrainsRuntime) (JBR) `jbr_jcef` 25.0.3,
build `b496.62`. JBR includes JCEF (embedded Chromium), which `rbxslicer-ui` needs, so stock
OpenJDK or Temurin will not work.

The module downloads JetBrains' standard builds. No JVM source is compiled.

The same runtime has two uses:

- the `rbxslicer` module bundles it into the installer;
- developers can extract it and use it as the `jetbrains`/`25` Maven toolchain that `rbxslicer-ui`
  requires (see [Using the runtime as the rbxslicer-ui toolchain](#using-the-runtime-as-the-rbxslicer-ui-toolchain)).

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
| `target/jvm/rbxslicer-jvm-25.0.3-b496.62-jbr.tar.gz` | The same runtime as a tarball, with a top-level `jbr/` folder |

`mvn install` places the tarball in `~/.m2` as
`org/rbxslicer/rbxslicer-jvm/25.0.3-b496.62/rbxslicer-jvm-25.0.3-b496.62-jbr-<classifier>.tar.gz`.

`<classifier>` is `osx-aarch64`, `osx-x64`, `osx-universal`, `linux-x64`, `linux-aarch64` or
`windows-x64`.

The location of `java.home` inside `jbr/` depends on the OS:

| OS | `java.home` |
|---|---|
| macOS | `jbr/Contents/Home` |
| macOS, universal build | `jbr/Contents/Home` on Apple silicon, `jbr/Contents/Home-x64` on Intel |
| Linux, Windows | `jbr` |

## Using the runtime as the rbxslicer-ui toolchain

`rbxslicer-ui` builds and runs on JBR. Its `pom.xml` requires a Maven toolchain with vendor
`jetbrains` and version `25`, looked up in `~/.m2/toolchains.xml`. Any `jbr_jcef` 25 install works.
Using the one this module downloads keeps development on the same runtime the app ships with.

1. Build this module (see [Building](#building)).

2. Extract the tarball to a permanent location. Do not point the toolchain at `target/`, because
   `mvn clean` deletes it.

   ```bash
   mkdir -p ~/jdks/rbxslicer-jvm-25.0.3-b496.62
   tar -xzf ~/.m2/repository/org/rbxslicer/rbxslicer-jvm/25.0.3-b496.62/rbxslicer-jvm-25.0.3-b496.62-jbr-osx-aarch64.tar.gz \
       -C ~/jdks/rbxslicer-jvm-25.0.3-b496.62
   ```

   Replace `osx-aarch64` with your classifier.

3. Check that it runs:

   ```bash
   ~/jdks/rbxslicer-jvm-25.0.3-b496.62/jbr/Contents/Home/bin/java -version
   ```

   The output names `JBR-25.0.3+9-496.62-jcef`. On Linux and Windows, `bin/java` is directly under
   `jbr/`.

4. Add a toolchain entry to `~/.m2/toolchains.xml` (create the file if it does not exist).
   `jdkHome` is the `java.home` from the [Output](#output) table, as an absolute path:

   ```xml
   <?xml version="1.0" encoding="UTF-8"?>
   <toolchains>
   	<toolchain>
   		<type>jdk</type>
   		<provides>
   			<version>25</version>
   			<vendor>jetbrains</vendor>
   		</provides>
   		<configuration>
   			<jdkHome>/Users/you/jdks/rbxslicer-jvm-25.0.3-b496.62/jbr/Contents/Home</jdkHome>
   		</configuration>
   	</toolchain>
   </toolchains>
   ```

   If the file already has a `jetbrains`/`25` entry, replace its `jdkHome` instead of adding a
   second entry.

5. Rebuild `rbxslicer-ui`. The build records the toolchain's home in `target/jbr.home`, and
   `mvn exec:exec` launches that JDK, so it must be rebuilt after the toolchain changes:

   ```bash
   cd ../rbxslicer-ui
   mvn clean install
   mvn exec:exec
   ```

When the JBR version in this module changes, repeat these steps with the new version and update
`jdkHome`. The toolchain entry does not follow this module automatically.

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

For the `rbxslicer-ui` toolchain, use the host's own build rather than the universal one.
