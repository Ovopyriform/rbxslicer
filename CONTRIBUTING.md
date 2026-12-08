# Contributing

How to work on rbxslicer's code. For what the modules are and how they fit together, read
[ARCHITECTURE.md](ARCHITECTURE.md) first.

## Set up

Follow [rbxslicer-ui/README.md](rbxslicer-ui/README.md) to install the toolchain (JDK 25, Maven,
Node.js, JetBrains Runtime) and build CuraEngine. You only need the STEP helper
([rbxslicer-occt](rbxslicer-occt/README.md)) to work on STEP import.

## Build and test

Build every library and `rbxslicer-ui`:

```bash
cd rbxslicer-build
mvn clean install
```

`rbxslicer-workflow` depends on `rbxslicer-curaengine`, which this aggregator does not build. Install
it first (`cd rbxslicer-curaengine && mvn install`) and keep it and `rbxslicer-build`'s own POM
(`cd rbxslicer-build && mvn -N install`) current. A stale install compiles but fails `mvn test` with
`Module com.google.protobuf not found`.

Each module also builds and tests on its own:

```bash
cd rbxslicer-<module>
mvn clean install
mvn test -Dtest=SomeTest          # one test class
```

Most library modules have a Swing debug harness for trying the library without the app:

```bash
cd rbxslicer-material             # also printer, printhead, printprofile, model, macro, workflow
mvn exec:exec
```

Tests that need a native binary run under `-Pnative`, for example
`cd rbxslicer-workflow && mvn verify -Pnative` slices with a real CuraEngine.

## Run the app

See [Running](rbxslicer-ui/README.md#running) and
[Web UI development](rbxslicer-ui/README.md#web-ui-development) in `rbxslicer-ui`'s README: the app
can load its UI from a Vite dev server, so web changes reload without rebuilding Java.

Web tests run in Chromium through Playwright (`cd rbxslicer-ui/ui && npm test`). The 3D viewport
tests can time out under the parallel run; use `npm test -- --concurrency 1` before treating a
failure as real.

## Pitfalls

- **An open Java IDE can break command-line builds.** A Java language server (for example VS Code's
  Java extension) builds into the same `target/` directories in the background. A `mvn` failure
  reporting `Unresolved compilation problems`, or classes in impossible packages, is that build
  racing yours. Retry once the IDE settles before concluding the code is broken.
- **avaje-inject must stay at 12.7-RC2 or later.** 12.6's Maven plugin crashes any module that uses
  a bean from another module.
- **`clean` from `rbxslicer/` recompiles CuraEngine.** See [rbxslicer/README.md](rbxslicer/README.md#building).

## Code style

- Tabs for indentation. Allman braces for multi-statement blocks.
- Guard clauses: return or throw early rather than nesting.
- `I` prefix for interfaces, `A` prefix for abstract classes.
- Loggers: `private static final Logger LOGGER = LogManager.getLogger();`
- Utility classes: `final`, private constructor, static methods only.
- Jackson: `@JsonCreator` on the constructor, `@JsonProperty` on its parameters, `final` fields, no
  setters.
- Constructor injection; JavaDoc on public API.
- Tests: JUnit 5, Mockito and AssertJ. Test behaviour through the public interface, not
  implementation details.

[CLAUDE.md](CLAUDE.md) holds the full conventions and per-module notes.

## Documentation

- A module that owns a file format keeps its spec beside it (`RBX*_FORMAT.md`). Change the spec with
  the format.
- A module that ports legacy behaviour records each decision in its `PORTING_LEDGER.md`.
- Each module's `CLAUDE.md` records its design and current status; keep it true when you change the
  module.
