# rbxslicer-ui

The rbxslicer desktop application: a Swing/AWT shell hosting an embedded Chromium browser (JCEF)
that renders a web UI built with Lit and Vite.

The build:

1. Installs the web dependencies with npm and builds the web UI with Vite into
   `src/main/resources/ui/`.
2. Compiles the Java shell with the JetBrains Runtime toolchain.
3. Runs the Java tests and packages the jar.

It runs on [JetBrains Runtime](https://github.com/JetBrains/JetBrainsRuntime) (JBR) with JCEF, not
on stock OpenJDK. See [CLAUDE.md](CLAUDE.md) and
[jcef-lit-architecture.md](jcef-lit-architecture.md) for design notes.

## Prerequisites (macOS)

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 | Runs Maven |
| JetBrains Runtime SDK with JCEF (`jbrsdk_jcef`) | 25 | Compiles and runs this module |
| Maven | 3.9.0+ | |
| Node.js | 22.12+ | |
| npm | recent | |
| Git | any recent | |

This module also depends on `rbxslicer-curaengine`, which has its own native toolchain. Set that up
first by following [its README](../rbxslicer-curaengine/README.md). STEP import additionally needs
[`rbxslicer-occt`](../rbxslicer-occt/README.md).

### 1. Build tools

Use **either** Homebrew **or** MacPorts.

#### Homebrew

Install [Homebrew](https://brew.sh), then:

```bash
brew install git node uv maven openjdk@25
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
sudo port install git nodejs24 npm11 uv maven3 openjdk25
sudo port select --set maven maven3
```

Add to your shell profile (`~/.zshrc`):

```bash
export JAVA_HOME=/opt/local/Library/Java/JavaVirtualMachines/jdk-25-macports.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
```

### 2. JetBrains Runtime

Install the `jbrsdk_jcef` build matching the version the application ships (`25.0.3-b496.62`, set
by `rbxslicer-jvm.version` in `../rbxslicer-build/pom.xml`). Choose the architecture of your Mac:
`aarch64` for Apple silicon, `x64` for Intel.

```bash
JBR=jbrsdk_jcef-25.0.3-osx-aarch64-b496.62     # Intel: replace aarch64 with x64
URL=https://cache-redirector.jetbrains.com/intellij-jbr

cd ~/Downloads
curl -fLO "$URL/$JBR.tar.gz"
curl -fLO "$URL/$JBR.tar.gz.checksum"
shasum -a 512 -c "$JBR.tar.gz.checksum"        # must report OK
sudo tar -xzf "$JBR.tar.gz" -C /Library/Java/JavaVirtualMachines
```

Leave `JAVA_HOME` pointing at the JDK from step 1. Maven picks up JBR through the toolchain file.

### 3. Maven toolchain

Create `~/.m2/toolchains.xml`, or add the `<toolchain>` element to your existing one:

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
			<jdkHome>/Library/Java/JavaVirtualMachines/jbrsdk_jcef-25.0.3-osx-aarch64-b496.62/Contents/Home</jdkHome>
		</configuration>
	</toolchain>
</toolchains>
```

On Intel, replace `aarch64` with `x64` in `jdkHome`. This is the only place the JBR path is
configured.

### 4. Check the installation

```bash
java -version        # must report 25
mvn -version         # "Java version" must report 25
node --version       # v22.12 or later
npm --version
"/Library/Java/JavaVirtualMachines/jbrsdk_jcef-25.0.3-osx-aarch64-b496.62/Contents/Home/bin/java" --list-modules | grep -E '^(jcef|jdk\.compiler)@'
```

The last command must list both `jcef` and `jdk.compiler`. On Intel, replace `aarch64` with `x64`.

## Building (macOS)

Build the native modules first, then the Java reactor, which includes this module. From the
repository root:

```bash
(cd rbxslicer-curaengine && mvn clean install)   # first build takes 30–60 minutes
(cd rbxslicer-occt && mvn clean install)         # only needed for STEP import
(cd rbxslicer-build && mvn clean install)
```

Once the other modules are installed in `~/.m2`, this module can be rebuilt on its own:

```bash
cd rbxslicer-ui
mvn clean install
```

## Running

```bash
cd rbxslicer-ui
mvn -Pnative exec:exec    # with slicing and STEP import
mvn exec:exec             # without the native binaries
```

`-Pnative` needs both `rbxslicer-curaengine` and `rbxslicer-occt` installed. For a universal
CuraEngine build, add `-Dcuraengine.classifier=osx-universal`.

`exec:exec` launches the JDK recorded in `target/jbr.home` by the last build. Build once before
running, and rebuild after changing the toolchain.

## Web UI development

Start the Vite development server:

```bash
cd rbxslicer-ui/ui
npm install
npm run dev
```

In a second terminal, run the application against it:

```bash
cd rbxslicer-ui
JDK_JAVA_OPTIONS=-Ddev.ui.url=http://localhost:5173 mvn -Pnative exec:exec
```

### Web tests

The tests run in Chromium through Playwright. Install the browser once:

```bash
cd rbxslicer-ui/ui
npx playwright install chromium
```

Then:

```bash
npm test
npm test -- --concurrency 1   # serial, if the parallel run has load-sensitive failures
```

## Packaging

To build an installer, see [`rbxslicer`](../rbxslicer/CLAUDE.md).

## Windows

To be completed.

## Linux

To be completed.
