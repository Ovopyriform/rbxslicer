# rbxslicer-curaengine

Builds a redistributable [CuraEngine](https://github.com/Ultimaker/CuraEngine) for rbxslicer.

The module also provides a Java API to extract the bundled binary
(`org.rbxslicer.curaengine.CuraEngineDistribution`) and a client for CuraEngine's Arcus socket
protocol (`org.rbxslicer.curaengine.arcus`).

It is deliberately not part of the `rbxslicer-build` reactor, because of the native build. See
[CLAUDE.md](CLAUDE.md) for design notes.

## Build process

`mvn install` runs these steps:

1. Clones CuraEngine at the tag matching this module's version (currently `5.13.0`) into
   `target/curaengine-src`.
2. Compiles CuraEngine and its dependencies with Conan 2. On the first build, if the Conan home has
   no `profiles/cura.jinja`, it installs the
   [Ultimaker Conan configuration](https://github.com/Ultimaker/conan-config)
   (`conan config install`) and runs `conan profile detect --exist-ok`.
3. Relocates the binary and shared libraries into `target/dist` so they no longer reference the
   build machine.
4. Packages the result as a `natives-<classifier>` jar and a `dist-<classifier>` zip, including the
   `fdmprinter.def.json` / `fdmextruder.def.json` setting definitions.
5. Verifies the packaged binary runs.

## Build environment

These are needed on every platform. The platform sections below say how to install them.

| Tool | Version | Notes |
|---|---|---|
| C++ toolchain | C++20 capable | Xcode on macOS, Visual Studio on Windows |
| JDK | 25 | The build runs `java` from `PATH`; `java -version` and `mvn -version` must both report 25 |
| Maven | 3.9.0+ | |
| Git | any recent | |
| CMake | recent | |
| Ninja | recent | |
| Conan | 2.7.0+ | 2.35.0+ with Visual Studio 2026 |
| Disk space | 10 GB free | A first build fills the Conan cache with about 2 GB, plus temporary build folders |

Conan keeps its cache in `CONAN_HOME` if set, otherwise in `~/.conan2`.

## Building

```bash
cd rbxslicer-curaengine
mvn clean install
```

The first build compiles several dependencies from source. Later builds reuse the Conan cache and
are much faster.

Other build commands:

```bash
mvn verify -Pnative -Dcuraengine.skipBuild=true   # run the smoke test against an existing build
mvn install -Dcuraengine.skipBuild=true           # repackage and verify an existing build
```

- `mvn verify` and `mvn install` both rerun the CuraEngine build unless you pass
  `-Dcuraengine.skipBuild=true`.
- `skipBuild=true` needs an existing `target/curaengine-src` and `target/dist`.
- `mvn clean` deletes both of those, so the next build compiles CuraEngine again.

## Output

| Path | Contents |
|---|---|
| `target/dist/curaengine/<classifier>/` | Relocated binary, libraries, definitions, licence, manifest |
| `target/rbxslicer-curaengine-5.13.0-natives-<classifier>.jar` | The same files as classpath resources |
| `target/rbxslicer-curaengine-5.13.0-dist-<classifier>.zip` | The same files for installer packaging |

`<classifier>` is `osx-aarch_64`, `osx-x86_64`, `osx-universal` or `windows-x86_64`.

`mvn install` also places these artifacts in `~/.m2`. Modules that depend on this one also need the
parent POM installed:

```bash
cd ../rbxslicer-build
mvn -N install
```

## macOS

The built binaries require macOS 13.0 or later. A first build takes roughly 30–60 minutes.

### Prerequisites

| Tool | Notes |
|---|---|
| Xcode or Command Line Tools | Provides Apple Clang, `codesign`, `otool`, `install_name_tool`, `lipo` |
| Package manager | [Homebrew](https://brew.sh) on Apple silicon, [MacPorts](https://www.macports.org) on x86_64 |
| uv | Installs Conan |

### Setup

1. Install Xcode from the App Store or from
   [Apple Developer downloads](https://developer.apple.com/download/all/). Choose a version that
   supports your macOS release. Then run:

   ```bash
   sudo xcode-select -s /Applications/Xcode.app/Contents/Developer
   sudo xcodebuild -license accept
   sudo xcodebuild -runFirstLaunch
   ```

   Alternatively, install only the Command Line Tools: `xcode-select --install`.

2. Install the JDK, Maven, Git, CMake, Ninja and uv with your package manager. Make sure `java`
   on `PATH` is JDK 25.

3. Install Conan:

   ```bash
   uv tool install "conan>=2.7.0"
   uv tool update-shell
   ```

4. Open a new terminal and check the installation:

   ```bash
   clang --version
   java -version        # must report 25
   mvn -version         # "Java version" must report 25
   cmake --version
   ninja --version
   conan --version      # 2.7.0 or later
   ```

### Universal binary (arm64 + x86_64) [Experimental]

```bash
mvn clean install -Dcuraengine.universal=true
```

This builds both architectures, so it takes about twice as long. On Apple silicon, install Rosetta
so that the x86_64 slice can be run during verification:

```bash
softwareupdate --install-rosetta
```

A real x86_64 cross-build of CuraEngine has not yet been verified.

## Windows

Verified on Windows 10 x86_64 with Visual Studio Community 2026. A first build took about
13 minutes.

### Prerequisites

| Tool | Notes |
|---|---|
| Visual Studio 2022 or 2026 (or Build Tools) | "Desktop development with C++" workload, including "C++ CMake tools for Windows" |
| Python 3 | Runs Conan |

CMake and Ninja do not need to be on `PATH`. Conan activates the Visual Studio developer
environment (`vcvarsall.bat`), which provides Visual Studio's bundled CMake. Conan builds its own
Ninja.

### Setup

1. Install Visual Studio with the workload above, plus the JDK, Maven, Git and Python.

2. Install Conan. Visual Studio 2026 (`msvc` 195) needs Conan 2.35.0 or later; older versions fail
   with an unknown compiler version.

   ```powershell
   pip install --upgrade conan
   conan --version      # 2.35.0 or later
   ```

3. Set `CONAN_HOME` to a folder without spaces:

   ```powershell
   [Environment]::SetEnvironmentVariable("CONAN_HOME", "C:\conan2", "User")
   ```

   This is required if your user folder path contains a space (for example
   `C:\Users\First Last`). With the default `~\.conan2` there, dependencies built with Meson
   (such as pkgconf) fail.

4. Open a new terminal and check that `echo $env:CONAN_HOME` prints the folder. A shell without
   `CONAN_HOME` silently uses `~\.conan2` again: an empty cache and a full rebuild.

### Notes

- In PowerShell, quote `-D` arguments: `mvn verify -Pnative "-Dcuraengine.skipBuild=true"`.
- `target/dist/curaengine/windows-x86_64/` holds `CuraEngine.exe` and its DLLs (`Arcus.dll`,
  `polyclipping.dll`, `tbb12.dll`, `tbbbind_2_5.dll`, `tbbmalloc.dll`, `tbbmalloc_proxy.dll`).
- A full drive fails the build with
  `OSError: [WinError 112] There is not enough space on the disk`.

## Linux

To be completed.
