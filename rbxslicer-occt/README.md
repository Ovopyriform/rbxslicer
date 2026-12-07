# rbxslicer-occt

Builds `step2mesh`, the native helper rbxslicer uses to tessellate STEP files, statically linked
against [OpenCASCADE](https://dev.opencascade.org) (OCCT).

The module has no Java API. `rbxslicer-mesh` finds the helper on the classpath and runs it as a
subprocess.

It is deliberately not part of the `rbxslicer-build` reactor, because of the native build. See
[CLAUDE.md](CLAUDE.md) for design notes.

## Build process

`mvn install` runs these steps:

1. Compiles OpenCASCADE at the release matching this module's version (currently `7.9.1`) and its
   dependencies with Conan 2. The build runs `conan profile detect --exist-ok` and uses the
   `default` profile.
2. Compiles `step2mesh` against them with CMake.
3. Prepares the executable for distribution: strips and ad hoc signs it on macOS, strips it on
   Linux. On Windows, it adds the Visual C++ runtime DLLs the executable needs (see
   [Windows](#windows)).
4. Packages it, with a manifest and the dependency licences, as a `natives-<classifier>` jar.
5. Verifies that it needs only system libraries (or bundled ones on Windows), runs from a scrubbed
   environment, and tessellates a test cube into 12 triangles.

## Build environment

These are needed on every platform. The platform sections below say how to install them.

| Tool | Version | Notes |
|---|---|---|
| C++ toolchain | C++17 capable | Xcode on macOS, Visual Studio on Windows |
| JDK | 25 | The build runs `java` from `PATH`; `java -version` and `mvn -version` must both report 25 |
| Maven | 3.9.0+ | |
| CMake | recent | |
| Ninja | recent | |
| Python | 3.10+ | Building freetype runs Meson with it; must be the `python3` first on `PATH` |
| Conan | 2.7.0+ | 2.35.0+ with Visual Studio 2026 |

Conan keeps its cache in `CONAN_HOME` if set, otherwise in `~/.conan2`.

## Building

```bash
cd rbxslicer-occt
mvn clean install
```

The first build compiles OpenCASCADE and its dependencies from source. Later builds reuse the Conan
cache and are much faster.

Other build commands:

```bash
mvn install -Docct.skipBuild=true              # repackage and verify an existing build
cd ../rbxslicer-mesh && mvn verify -Pnative    # test STEP reading against the installed helper
```

- `skipBuild=true` needs an existing `target/dist`.
- `mvn clean` deletes it, so the next build compiles `step2mesh` again. The OpenCASCADE build
  stays in the Conan cache.

## Output

| Path | Contents |
|---|---|
| `target/dist/occt/<classifier>/` | `step2mesh`, licences, manifest (plus runtime DLLs on Windows) |
| `target/rbxslicer-occt-7.9.1-natives-<classifier>.jar` | The same files as classpath resources |

`<classifier>` is `osx-aarch_64`, `osx-x86_64` or `windows-x86_64`. There is no universal macOS
build.

`mvn install` also places the jar in `~/.m2`. Modules that depend on this one also need the parent
POM installed:

```bash
cd ../rbxslicer-build
mvn -N install
```

## macOS

The built helper requires macOS 13.0 or later.

### Prerequisites

| Tool | Notes |
|---|---|
| Xcode or Command Line Tools | Provides Apple Clang, `codesign`, `strip`, `otool` |
| Package manager | [Homebrew](https://brew.sh) or [MacPorts](https://www.macports.org) |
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

2. Install the JDK, Maven, CMake, Ninja, Python and uv with your package manager.

   Homebrew:

   ```bash
   brew install cmake ninja python uv maven openjdk@25
   ```

   `openjdk@25` is keg-only, so add it to your shell profile (`~/.zshrc`):

   ```bash
   export JAVA_HOME="$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home"
   export PATH="$JAVA_HOME/bin:$PATH"
   ```

   MacPorts:

   ```bash
   sudo port selfupdate
   sudo port install cmake ninja python314 uv maven3 openjdk25
   sudo port select --set maven maven3
   sudo port select --set python3 python314
   ```

   Add to your shell profile (`~/.zshrc`):

   ```bash
   export JAVA_HOME=/opt/local/Library/Java/JavaVirtualMachines/jdk-25-macports.jdk/Contents/Home
   export PATH="$JAVA_HOME/bin:$PATH"
   ```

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
   python3 --version    # 3.10 or later
   conan --version      # 2.7.0 or later
   ```

### Notes

- An older `python3` fails the build while compiling freetype, with
  `Meson works correctly only with python 3.10+`.

## Windows

Verified on Windows 10 x86_64 with Visual Studio Community 2026. A first build took about
43 minutes.

### Prerequisites

| Tool | Notes |
|---|---|
| Visual Studio 2022 or 2026 (or Build Tools) | "Desktop development with C++" workload, including "C++ CMake tools for Windows" |
| Python 3.10+ | Runs Conan and Meson |

CMake and Ninja do not need to be on `PATH`. The build tells Conan to use Ninja, so Conan
activates the Visual Studio developer environment (`vcvarsall.bat`). That environment provides
Visual Studio's bundled CMake and Ninja, for the dependencies and for `step2mesh` itself.

### Setup

1. Install Visual Studio with the workload above, plus the JDK, Maven and Python.

2. Install Conan. Visual Studio 2026 (`msvc` 195) needs Conan 2.35.0 or later; older versions
   fail with an unknown compiler version.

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
   (such as pkgconf and freetype) fail. `rbxslicer-curaengine` needs the same setting, and both
   modules can share the cache.

4. Open a new terminal and check that `echo $env:CONAN_HOME` prints the folder. A shell without
   `CONAN_HOME` silently uses `~\.conan2` again: an empty cache and a full rebuild.

### Visual C++ runtime

`step2mesh.exe` needs the Visual C++ runtime (`msvcp140.dll`, `vcruntime140.dll`,
`vcruntime140_1.dll`). It is not part of Windows. The build copies these DLLs next to the
executable from the redistributable of the Visual Studio that built it, and lists them in the
manifest so `rbxslicer-mesh` extracts them too. Users do not need to install the VC++
Redistributable.

The verify step fails if the executable needs any DLL that is neither bundled nor part of Windows.

### Notes

- In PowerShell, quote `-D` arguments: `mvn install "-Docct.skipBuild=true"`.
- If the environment variable `NoDefaultCurrentDirectoryInExePath` is set, the tcl dependency
  fails with `'nmakehlp' is not recognized`, then `rules.vc(1054) : fatal error U1023`. An
  ordinary shell does not set it; some tools that launch shells do. Unset it for the build.

## Linux

To be completed.
