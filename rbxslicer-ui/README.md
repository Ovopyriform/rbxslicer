# rbxslicer-ui

The rbxslicer desktop application: a Swing/AWT shell hosting an embedded Chromium browser (JCEF)
that renders a web UI built with Lit and Vite.

It runs on [JetBrains Runtime](https://github.com/JetBrains/JetBrainsRuntime) (JBR) with JCEF, not
on stock OpenJDK. See [CLAUDE.md](CLAUDE.md) and
[jcef-lit-architecture.md](jcef-lit-architecture.md) for design notes.

This module depends on [`rbxslicer-curaengine`](../rbxslicer-curaengine/README.md), which has its
own native toolchain: set that up first. STEP import additionally needs
[`rbxslicer-occt`](../rbxslicer-occt/README.md).

## Build process

`mvn install` runs these steps:

1. Selects the JetBrains Runtime toolchain from `~/.m2/toolchains.xml` and records its home in
   `target/jbr.home`, for `mvn exec:exec` to launch.
2. Installs the web dependencies with npm and builds the web UI with Vite into
   `src/main/resources/ui/`.
3. Compiles the Java shell with the JetBrains Runtime toolchain.
4. Runs the Java tests and packages the jar.

## Build environment

These are needed on every platform. The platform sections below say how to install them.

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 | Runs Maven; `java -version` and `mvn -version` must both report 25. Any vendor |
| JetBrains Runtime SDK with JCEF (`jbrsdk_jcef`) | 25.0.5.1-b635.117 | Compiles and runs this module, through a Maven toolchain. Installed by one command: see [JetBrains Runtime toolchain](#jetbrains-runtime-toolchain) |
| Maven | 3.9.0+ | |
| Node.js | 22.12+ | |
| npm | recent | |
| Git | any recent | |

### JetBrains Runtime toolchain

This module compiles and runs on the JBR SDK, found through a `jetbrains`/`25` toolchain in
`~/.m2/toolchains.xml`. Install the SDK and set up the toolchain with one command, from the
repository root:

```bash
cd rbxslicer-jvm
mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true
```

It downloads the `jbrsdk_jcef` build matching the version the application ships, checks it, installs
it under `~/.rbxslicer/jdks`, and creates or updates the toolchain entry. See
[Setting up the development JDK](../rbxslicer-jvm/README.md#setting-up-the-development-jdk) for
what it does and its options; leave out `-Djbrsdk.writeToolchain=true` to only print the entry.
Run it again whenever the JBR version changes.

Leave `JAVA_HOME` pointing at your JDK 25: Maven runs on it and switches to JBR only where the
toolchain applies.

## Building

Build the native modules first, then the Java reactor, which includes this module. From the
repository root:

```bash
(cd rbxslicer-curaengine && mvn clean install)   # slow the first time: see its README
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

- `-Pnative` needs both `rbxslicer-curaengine` and `rbxslicer-occt` installed. For a universal
  CuraEngine build, add `-Dcuraengine.classifier=osx-universal`.
- `exec:exec` launches the JDK recorded in `target/jbr.home` by the last build. Build once before
  running, and rebuild after changing the toolchain.

## Web UI development

Start the Vite development server:

```bash
cd rbxslicer-ui/ui
npm install
npm run dev
```

In a second terminal, run the application against it by passing `-Ddev.ui.url=http://localhost:5173`
to the app's JVM through `JDK_JAVA_OPTIONS` (see your platform's section for the shell syntax):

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

## Output

| Path | Contents |
|---|---|
| `src/main/resources/ui/` | The built web UI, packaged into the jar at `/ui/` |
| `target/rbxslicer-ui-<version>.jar` | The application jar |
| `target/jbr.home` | The toolchain JDK that `mvn exec:exec` launches |

To build an installer, see [`rbxslicer`](../rbxslicer/README.md).

## macOS

### Prerequisites

| Tool | Notes |
|---|---|
| Package manager | [Homebrew](https://brew.sh) on Apple silicon, [MacPorts](https://www.macports.org) on x86_64 |

### Setup

1. Install the JDK, Maven, Git, Node.js and npm with your package manager. Make sure `java` on
   `PATH` is JDK 25.

2. Install the [JetBrains Runtime toolchain](#jetbrains-runtime-toolchain).

3. Open a new terminal and check the installation:

   ```bash
   java -version        # must report 25
   mvn -version         # "Java version" must report 25
   node --version       # v22.12 or later
   npm --version
   ```

## Windows

### Prerequisites

| Tool | Notes |
|---|---|
| `tar` | Built into Windows 10 and later; used to extract JBR |

### Setup

1. Install the JDK, Maven, Git, Node.js and npm. Make sure `java` on `PATH` is JDK 25.

2. Install the [JetBrains Runtime toolchain](#jetbrains-runtime-toolchain). In PowerShell:

   ```powershell
   cd rbxslicer-jvm
   mvn exec:exec@jbrsdk "-Djbrsdk.writeToolchain=true"
   ```

3. Open a new terminal and check the installation:

   ```powershell
   java -version        # must report 25
   mvn -version         # "Java version" must report 25
   node --version       # v22.12 or later
   npm --version
   ```

### Notes

- In PowerShell, quote `-D` arguments: `mvn test "-Dtest=SomeTest"`.
- To run against the Vite dev server from PowerShell, set the variable first:

  ```powershell
  $env:JDK_JAVA_OPTIONS = "-Ddev.ui.url=http://localhost:5173"
  mvn -Pnative exec:exec
  Remove-Item Env:JDK_JAVA_OPTIONS               # afterwards, so later Maven runs don't inherit it
  ```

## Linux

To be completed.
