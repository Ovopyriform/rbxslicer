# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-workflow`.

## What This Is

Standalone slice-pipeline orchestrator. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Wires together every pipeline-stage
library that already existed as an island — `rbxslicer-mesh` (geometry), `rbxslicer-project` (the
`.rbxproj` format), `rbxslicer-printprofile`/`rbxslicer-material`/`rbxslicer-printhead` (slice-time
settings inputs), `rbxslicer-macro` (`before_print`/`after_print` expansion),
`rbxslicer-postprocessor` (valved-nozzle gcode rewrite), `rbxslicer-curaengine` (the engine binary
+ Arcus client), `rbxslicer-printer` (`RegisteredPrinter`/`PrinterState` hardware inputs) — into
`project + materials + print profile -> CuraEngine (over Arcus) -> rbxslicer-postprocessor -> Robox
gcode written back into the .rbxproj`. Replaces the legacy `GCodeGeneratorTask`/`SlicerTask`/
`PostProcessorTask` chain (`openautomaker-base/.../services/gcodegenerator/`,`.../slicer/`,
`.../postProcessor/`) with no JavaFX anywhere — plain `java.util.concurrent`-friendly signatures
(`SliceWorkflow.run` takes a `BooleanSupplier`/`DoubleConsumer`, never throws a checked exception).
Not part of the `openautomaker-parent` reactor. Inherits version/plugin management from
`rbxslicer-parent` (a sibling module — see root CLAUDE.md) and still builds standalone from this
directory, Java 25.

**`rbxslicer-curaengine` is not in `rbxslicer-parent`'s `<modules>`** (native Conan build, by
design — see that module's CLAUDE.md). A reactor build of `rbxslicer-parent` therefore requires a
prior standalone `cd rbxslicer-curaengine && mvn install` before this module (or any reactor build
including it) will resolve. **If that install is stale** (built before this module existed, or
before `rbxslicer-parent`'s own `dependencyManagement` gained the `protobuf-java`/mesh/workflow
entries it now has), the symptom is a confusing one: `mvn compile` succeeds but `mvn test` fails at
JVM boot with `java.lang.module.FindException: Module com.google.protobuf not found, required by
org.rbxslicer.curaengine` — Maven silently drops `rbxslicer-curaengine`'s own dependencies from
this module's resolved graph rather than erroring at resolve time, because the *installed*
`rbxslicer-curaengine` POM's parent lookup (by GAV, not `relativePath`, since it's a
already-installed dependency here, not a reactor sibling) resolved to a stale
`rbxslicer-parent` POM in `~/.m2` with no `protobuf-java` entry. Fix: reinstall both, in order —
`cd rbxslicer-curaengine && mvn install` then `cd rbxslicer-parent && mvn -N install` (or just
rebuild the whole reactor from `rbxslicer-parent`) — before touching this module.

**Building `SliceWorkflowIT` (the real-engine integration test) surfaced and fixed a real bug in
`rbxslicer-curaengine`'s `ArcusClient`, not just in this module** — worth knowing since it means
`rbxslicer-curaengine` itself needs to be reasonably current, not just resolvable. `ArcusClient.slice`
was calling `process.waitFor()` on the spawned `CuraEngine connect` process *before* closing the
Arcus connection; CuraEngine's own `connect` mode waits for either another `Slice` message or the
client disconnecting and has no other way to know a caller is done, so the old ordering hung
forever once slicing finished. Fixed (close the connection first, then wait with a bounded
timeout + `destroyForcibly()` fallback) and covered by that module's own test suite — see its
CLAUDE.md and `ArcusClientTest`. A `rbxslicer-curaengine` install older than this fix will hang
`SliceWorkflowIT` indefinitely rather than failing fast; the `native` profile's
`forkedProcessTimeoutInSeconds` safety net in this module's own `pom.xml` bounds that to ~2 minutes
regardless.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.workflow`) exports
`org.rbxslicer.workflow`, `.settings`, `.postprocess`, `.project`. `requires transitive` on
`org.rbxslicer.project`, `.printer`, `.printprofile`, `.material`, `.printhead`,
`.postprocessor`, `.curaengine`, `.mesh`, and `.macro` — each appears in this module's own public
API: `SliceJob`, `PrintContext`, `SliceOutcome`, `ISliceEngine` carry the first six; `TriangleMesh`
appears in `CuraSettingsAssembler.assemble`/`leafModelsInGcodeOrder`'s public signatures
(`Map<IProjectModel, TriangleMesh>`); `MacroExpander` appears in `PostProcessorFactory`'s public
constructor (`MacroSourceAdapter` itself stays internal). **No
`requires jdk.zipfs`** — this module never opens a `.rbxproj` itself; the geometry hash and cached
gcode settings `StalenessCheck` needs come from `SliceWorkflow`'s injected `IProjectReader`
(`RbxprojReader#readGeometryHash`/`#readGcodeSettings`), the one place in the reactor allowed to
touch the archive's zipfs — see `rbxslicer-project`'s own module-info for that real risk instead.
`requires java.desktop` for the Swing debug app only. No `opens` — nothing here is
`@JsonCreator`-based; every record/class in this module is constructed directly by Java code,
never by Jackson reflection. **`requires io.avaje.inject;`** and `requires static org.jspecify;`
(for `@Nullable` — see below), plus `provides io.avaje.inject.spi.InjectExtension with
org.rbxslicer.workflow.WorkflowModule;` — `SliceWorkflow` and `PostProcessorFactory` both carry
`@Singleton`/`@Inject` directly; `WorkflowInjectFactory` provides `ISliceEngine`/
`CuraEngineManifest` as `@Nullable` `@Bean`s that resolve to `null` when
`CuraEngineDistribution.isAvailable()` is false (the default build — `SliceWorkflow`'s `engine`/
`engineManifest` constructor params are marked `@Nullable` for exactly this, matching
`SliceWorkflowTestApp`'s pre-existing "no CuraEngine natives" branch). See root CLAUDE.md's
"RBXSlicer" section for the reactor-wide DI story, including the pinned `avaje-inject.version`
(12.6's Maven plugin has a confirmed cross-module bean resolution bug). When adding a new package
or a dependency on a JDK/third-party module, update this file and verify with a real
`mvn -o compile` — IDE diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-curaengine && mvn install    # prerequisite — not in rbxslicer-parent's reactor
cd rbxslicer-workflow
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # SliceWorkflowTestApp debug UI
mvn verify -Pnative                # + SliceWorkflowIT against a real CuraEngine binary
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.workflow` | `SliceWorkflow` (the four-phase orchestrator — PREPARE/SLICE/POSTPROCESS/WRITE; `isStale(project, rbxprojPath, printContext)` is the same staleness comparison `run` makes before `NOT_STALE`, without slicing or writing — it reads the geometry hash from the *saved* archive, so it sees an unsaved override change but not an unsaved placement change; `rbxslicer-ui` uses it for Preview's out-of-date banner), `SliceJob` (per-run inputs), `PrintContext` (hardware inputs, decoupled from live printer comms — see `PrintContext.fromRegisteredPrinter`), `SliceOutcome`/`SliceStatus`/`SlicePhase`, `ISliceEngine` (the seam to CuraEngine) + `ArcusSliceEngine` (the real implementation, over `rbxslicer-curaengine`'s `ArcusClient`), `SliceValidator` (PREPARE-time checks: unreadable models, models outside the print volume — `PORTING_LEDGER.md` W-25) |
| `org.rbxslicer.workflow.settings` | `CuraSettingsAssembler` (project + resolved profile + `PrintContext` -> a fully-resolved `SliceRequest` — every setting CuraEngine's `connect` mode could look up, since that mode has no defaults fallback), `DerivedProfileSettings` (the formula-driven Cura settings the engine reads but the schema can only default — `infill_line_distance`, `wall_line_width_0`/`_x` computed from the profile's density and line width, the whole `speed_print` tree, and the children of the parents the bundled profiles set: support roof/floor pattern and width, top/bottom skin pre-shrink and expansion; `effectiveSettings(profile)` is its public view of a profile's engine-effective values; `PORTING_LEDGER.md` W-16, W-26), `CuraValueFormatter` (typed Cura value -> the exact wire string CuraEngine's own `Settings::get<T>` parses — confirmed against the real CuraEngine source, not guessed), `MachineSettings` (printer/nozzle hardware -> `machine_*`/`mesh_position_*` settings), `MaterialSettingsOverlay` (material -> `material_*` settings, plus the two legacy material hacks), `WholePrintNozzle` (a spiralised print on a single-material head with two nozzles prints entirely through the profile's `wall_extruder_nr`: `of` names the nozzle, `route` rewrites every extruder-typed setting plus `roboxSettings.firstLayerNozzle` to it; `CuraSettingsAssembler` and `PostProcessorFactory` both apply it — Cura and the post-processor each read their own copy of the routing) |
| `org.rbxslicer.workflow.postprocess` | `PostProcessorFactory` (resolved profile + `PrintContext` + project -> a fully-constructed `PostProcessor`), `JobIdGenerator` (16-digit job ids), `FileGCodeSink` (package-private `IGCodeSink` over a `Writer` — `rbxslicer-postprocessor`'s own `output.BufferedGCodeWriter` equivalent isn't exported from that module, so this module carries its own tiny copy; reach it via `PostProcessorFactory.sinkFor`) |
| `org.rbxslicer.workflow.project` | `GcodeSettingsBuilder` (`PrintContext` + resolved profile + geometry hash -> the `GcodeSettingsData` snapshot staleness is judged against), `StalenessCheck` (pure comparison — `SliceWorkflow` supplies the cached snapshot via its injected `IProjectReader#readGcodeSettings`, and the geometry hash via `IProjectReader#readGeometryHash`; no archive access lives in this module) |
| `org.rbxslicer.workflow.debug` | `SliceWorkflowTestApp` — Swing debug harness, `mvn exec:exec` |

## Reference Docs

`SLICE_WORKFLOW.md` in this directory is the behavioural spec: the four-phase pipeline in detail,
why global/per-extruder settings layer the way they do (confirmed against CuraEngine's own source,
not assumed), the mesh coordinate convention, and every adapter this module owns because no other
`rbxslicer-*` module had a natural home for it. `PORTING_LEDGER.md` is the per-behaviour fidelity
record against the legacy `GCodeGeneratorTask`/`PostProcessorTask` chain — verdicts, legacy
citations, and which real bugs were fixed rather than carried forward.

## Testing

JUnit 5 + Mockito + AssertJ. `SliceWorkflowTest` is the core end-to-end proof: a fake `ISliceEngine`
returns a real captured Cura gcode fixture (`src/test/resources/golden/cura_2_colour_dice.gcode`,
copied from `rbxslicer-postprocessor`'s own golden harness — see that file's provenance note in
`SLICE_WORKFLOW.md`) driving a real `PostProcessor` run end to end with no native CuraEngine
needed; it covers first-run success (gcode + `;#Statistics:` written into the archive), a second
run without `force` reporting `NOT_STALE` without invoking the engine again, `force` re-slicing
regardless, an empty project failing PREPARE without ever calling the engine, and a changed project setting override keeping the same profile id re-slicing (and reaching the engine request) while an unchanged one stays `NOT_STALE`.
`CuraSettingsAssemblerTest` pins global/per-extruder settings layering (every schema default with
a literal value lands in the global map, `machine_extruder_count` lands in global not per-extruder,
nested-group transform composition). `CuraValueFormatterTest`/`MaterialSettingsOverlayTest` pin the
per-type wire format and the two legacy material hacks (including the ABS-raft copy-paste bug
fixed, not carried forward — see `PORTING_LEDGER.md`). `PrintContextTest`, `JobIdGeneratorTest`,
`PostProcessorFactoryTest` (object-to-nozzle mapping, stylus suppression) round out the unit layer.
`SliceWorkflowIT` (native profile only, `mvn verify -Pnative`) is the one test that drives a real
CuraEngine binary end to end — see `SLICE_WORKFLOW.md` for what it proves that the fake-engine test
above cannot. It asserts on CuraEngine's *raw* output (relative extrusion, none of Cura's own
`G28`/`M109`/`M190` start-end block), slices every bundled head, and checks **a model prints where it was
placed** — the test to run after touching `MachineSettings` or any mesh/placement code. Three real bugs
were invisible for the lifetime of the earlier "some gcode came back" assertion: wrong E mode, a half-bed
placement shift, and valveless heads that could not slice at all (`PORTING_LEDGER.md` W-12/W-17/W-19).

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER` field,
no Lombok in this module).
