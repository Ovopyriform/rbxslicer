# rbxslicer-occt

Builds `step2mesh`, the native helper rbxslicer uses to tessellate STEP files, statically linked
against [OpenCASCADE](https://dev.opencascade.org) (OCCT).

The build:

1. Compiles OpenCASCADE at the release matching this module's version (currently `7.9.1`) and its
   dependencies with Conan 2.
2. Compiles `step2mesh` against them with CMake.
3. Strips and ad hoc signs the executable.
4. Packages it, with a manifest and the dependency licences, as a `natives-<classifier>` jar.
5. Verifies that it links only system libraries and tessellates a test cube.

The module has no Java API. `rbxslicer-mesh` finds the helper on the classpath and runs it as a
subprocess.

It is deliberately not part of the `rbxslicer-build` reactor, because of the native build. See
[CLAUDE.md](CLAUDE.md) for design notes.

## Prerequisites (macOS)

| Tool | Version | Notes |
|---|---|---|
| Xcode (or Command Line Tools) | C++17 capable | Provides Apple Clang, `codesign`, `strip`, `otool` |
| JDK | 25 | |
| Maven | 3.9.0+ | |
| CMake | recent | |
| Ninja | recent | |
| Python | 3.10+ | Must be the `python3` first on `PATH` |
| uv | recent | Installs Conan |
| Conan | 2.7.0+ | Installed with uv |

The built helper requires macOS 13.0 or later.

### 1. Xcode

Install Xcode from the App Store or from
[Apple Developer downloads](https://developer.apple.com/download/all/) (choose a version that
supports your macOS release). Then:

```bash
sudo xcode-select -s /Applications/Xcode.app/Contents/Developer
sudo xcodebuild -license accept
sudo xcodebuild -runFirstLaunch
```

Alternatively, install only the Command Line Tools:

```bash
xcode-select --install
```

### 2. Build tools

Use **either** Homebrew **or** MacPorts.

#### Homebrew

Install [Homebrew](https://brew.sh), then:

```bash
brew install cmake ninja python uv maven openjdk@25
```

`openjdk@25` is keg-only, so add it to your shell profile (`~/.zshrc`):

```bash
export JAVA_HOME="$(brew --prefix openjdk@25)/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
```

#### MacPorts

Install [MacPorts](https://www.macports.org/install.php), then:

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

### 3. Conan (uv)

```bash
uv tool install "conan>=2.7.0"
uv tool update-shell
```

Open a new terminal so that `PATH` changes take effect.

The build runs `conan profile detect --exist-ok`.

### 4. Check the installation

```bash
xcode-select -p
clang --version
java -version        # must report 25
mvn -version         # "Java version" must report 25
cmake --version
ninja --version
python3 --version    # 3.10 or later
conan --version      # 2.7.0 or later
```

The build runs `java` from `PATH`, so both `java -version` and `mvn -version` must report 25.

An older `python3` fails the build while compiling freetype, with
`Meson works correctly only with python 3.10+`.

## Building (macOS)

```bash
cd rbxslicer-occt
mvn clean install
```

The first build compiles OpenCASCADE and its dependencies from source. Later builds reuse the Conan
cache in `~/.conan2` and are much faster.

### Other build commands

```bash
mvn install -Docct.skipBuild=true         # repackage and verify an existing build
cd ../rbxslicer-mesh && mvn verify -Pnative   # test STEP reading against the installed helper
```

`skipBuild=true` needs an existing `target/dist`.

### Output

`<classifier>` is `osx-aarch_64` or `osx-x86_64`. There is no universal build.

| Path | Contents |
|---|---|
| `target/dist/occt/<classifier>/` | `step2mesh`, licences, manifest |
| `target/rbxslicer-occt-7.9.1-natives-<classifier>.jar` | The same files as classpath resources |

`mvn install` also places the jar in `~/.m2`. Modules that depend on this one also need the parent
POM installed:

```bash
cd ../rbxslicer-build
mvn -N install
```

## Windows

To be completed.

## Linux

To be completed.
