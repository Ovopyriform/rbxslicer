# rbxslicer-curaengine

Builds a redistributable [CuraEngine](https://github.com/Ultimaker/CuraEngine) for rbxslicer.

The build:

1. Clones CuraEngine at the tag matching this module's version (currently `5.13.0`).
2. Compiles it and its dependencies with Conan 2.
3. Relocates the binary and shared libraries so they no longer reference the build machine.
4. Packages the result as a `natives-<classifier>` jar and a `dist-<classifier>` zip, including the
   `fdmprinter.def.json` / `fdmextruder.def.json` setting definitions.

The module also provides a Java API to extract the bundled binary
(`org.rbxslicer.curaengine.CuraEngineDistribution`) and a client for CuraEngine's Arcus socket
protocol (`org.rbxslicer.curaengine.arcus`).

It is deliberately not part of the `rbxslicer-build` reactor, because of the native build. See
[CLAUDE.md](CLAUDE.md) for design notes.

## Prerequisites (macOS)

| Tool | Version | Notes |
|---|---|---|
| Xcode (or Command Line Tools) | C++20 capable | Provides Apple Clang, `codesign`, `otool`, `install_name_tool`, `lipo` |
| JDK | 25 | |
| Maven | 3.9.0+ | |
| Git | any recent | |
| CMake | recent | |
| Ninja | recent | |
| uv | recent | Installs the Python tools |
| Conan | 2.7.0+ | Installed with uv |

The built binaries require macOS 13.0 or later.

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
brew install git cmake ninja uv maven openjdk@25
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
sudo port install git cmake ninja uv maven3 openjdk25
sudo port select --set maven maven3
```

Add to your shell profile (`~/.zshrc`):

```bash
export JAVA_HOME=/opt/local/Library/Java/JavaVirtualMachines/jdk-25-macports.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
```

### 3. Python packages (uv)

```bash
uv tool install "conan>=2.7.0"
uv tool update-shell
```

Open a new terminal so that `PATH` changes take effect.

On the first build, if `~/.conan2/profiles/cura.jinja` does not exist, the build installs the
[Ultimaker Conan configuration](https://github.com/Ultimaker/conan-config) into your Conan home
(`conan config install`). It also runs `conan profile detect --exist-ok`.

### 4. Check the installation

```bash
xcode-select -p
clang --version
java -version        # must report 25
mvn -version         # "Java version" must report 25
cmake --version
ninja --version
conan --version      # 2.7.0 or later
```

The build runs `java` from `PATH`, so both `java -version` and `mvn -version` must report 25.

## Building (macOS)

```bash
cd rbxslicer-curaengine
mvn clean install
```

The first build compiles several dependencies from source and takes roughly 30–60 minutes. Later
builds reuse the Conan cache in `~/.conan2` and are much faster.

Note that `mvn clean` deletes both the CuraEngine clone and the built distribution under `target/`.

### Other build commands

```bash
mvn verify -Pnative                       # also run the smoke test against the packaged binary
mvn install -Dcuraengine.skipBuild=true   # repackage and verify an existing build
```

`skipBuild=true` needs an existing `target/curaengine-src` and `target/dist`.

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

### Output

`<classifier>` is `osx-aarch_64`, `osx-x86_64` or `osx-universal`.

| Path | Contents |
|---|---|
| `target/dist/curaengine/<classifier>/` | Relocated binary, libraries, definitions, licence, manifest |
| `target/rbxslicer-curaengine-5.13.0-natives-<classifier>.jar` | The same files as classpath resources |
| `target/rbxslicer-curaengine-5.13.0-dist-<classifier>.zip` | The same files for installer packaging |

`mvn install` also places these artifacts in `~/.m2`. Modules that depend on this one also need the
parent POM installed:

```bash
cd ../rbxslicer-build
mvn -N install
```

## Windows

To be completed.

## Linux

To be completed.
