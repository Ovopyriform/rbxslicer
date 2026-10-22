# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-material`.

## What This Is

Standalone material (filament) library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads the legacy AutoMaker
`.roboxfilament` format, defines a new JSON `.rbxmaterial` format, and ships a bundled default
set migrated from the legacy catalog. Also tracks a per-user set of favourited material ids,
persisted via `java.util.prefs` — see "Favourites" below. Not part of the `openautomaker-parent`
reactor. Inherits version/plugin management from `rbxslicer-parent` (a sibling module — see root
CLAUDE.md) and still builds standalone from this directory, Java 25.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.material`) is committed
and live — the real Maven build compiles under it, not just the classpath. Exports
`org.rbxslicer.material` only; `debug`/`migrate` stay unexported (no external caller needs them).
`opens org.rbxslicer.material to com.fasterxml.jackson.databind` for `@JsonCreator`-based
deserialization. **`requires java.prefs`** — `PreferencesMaterialFavouritesStore` persists
per-user favourites (see "Favourites" below); a JDK platform module, so no new Maven dependency,
and the favourites types stayed in the existing (already `exports`ed) `org.rbxslicer.material`
package specifically to avoid a second `exports` clause — no new `opens` needed either, since a
favourite is a bare id with no Jackson involved. `requires io.avaje.inject;` and `provides
io.avaje.inject.spi.InjectExtension with org.rbxslicer.material.MaterialModule;` —
`MaterialLibraryManager` is provided as a container-managed singleton by `MaterialInjectFactory`,
which now has **two** `@Bean` methods: one for `MaterialFavouritesStore`
(`PreferencesMaterialFavouritesStore`) and one for `MaterialLibraryManager` itself, which takes
the favourites store as a method parameter so avaje wires it in (its user-override directory
resolved from `rbxslicer.userdir.materials`/`rbxslicer.userdir`, defaulting to
`~/.rbxslicer/materials`; see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI story,
including the pinned `avaje-inject.version`). When adding a new package or a dependency on a
JDK/third-party module, update this file and verify with a real `mvn -o compile` — IDE
diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-material
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # MaterialLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.material` | `RbxMaterial` (the `.rbxmaterial` JSON model), `MaterialType` (material family enum with wire code, density and default cooling), `MaterialCooling` (the part-cooling fan settings a material owns), `LegacyRoboxFilamentReader` (legacy `.roboxfilament` parser), `RbxMaterialCodec` (JSON read/write for `.rbxmaterial`), `MaterialLibraryManager` (loads bundled defaults + user materials, tracks per-user favourites), `MaterialFavouritesStore`/`PreferencesMaterialFavouritesStore` (persist favourited material ids — see "Favourites" below) |
| `org.rbxslicer.material.migrate` | `LegacyFilamentMigrator` — one-time tool that converts a directory of `.roboxfilament` files to `.rbxmaterial` + an `index.json`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.material.debug` | `MaterialLibraryTestApp` — Swing debug harness, `mvn exec:exec` — now with a favourites toggle column, a "Toggle favourite" button, and a "Show favourites only" filter |

## The `.rbxmaterial` Format

JSON, UTF-8. One material per file. Field names are a stable on-disk/wire contract — renaming one
is a breaking change for every bundled file and any user material saved by an older build. See
`RBXMATERIAL_FORMAT.md` for the full field reference (unit, who reads each field, the legacy
`.roboxfilament` key mapping), and in particular for `filamentMultiplier`/`feedRateMultiplier` —
the two calibration scalars `rbxslicer-workflow` now bakes into gcode, with a hard firmware
neutralisation contract that document explains.

## Cooling

`MaterialCooling` (a record: fan enabled/min %/max %/bridge %/full-speed layer, each mapped to a Cura
setting) is the part-cooling fan a material owns. `MaterialType#getDefaultCooling` is the default per
family; `RbxMaterial` carries five **nullable** overrides (`fanEnabled`, `fanSpeedMinPct`,
`fanSpeedMaxPct`, `bridgeFanSpeedPct`, `fanFullLayer`) and `getCooling()` merges them per field. Null
means inherit and is omitted from the JSON (`@JsonInclude(NON_NULL)`), so existing files are unchanged
and need no migration. The 17-arg `RbxMaterial` constructor is kept as an overload with no overrides;
`withCooling(...)` replaces the five (it is how `rbxslicer-printer`'s `ReelMaterialSync` carries them
over a resync, since the reel EEPROM has no fan field). Raw nullable getters are the `get*Override()`
methods; use `getCooling()` unless you specifically need to know whether a field is overridden. See
`RBXMATERIAL_FORMAT.md` "Cooling" for the defaults table and precedence against the print profile.

## Favourites

A per-user set of favourited material ids — `MaterialLibraryManager#isFavourite`/`setFavourite`/
`getFavourites`/`getFavouriteMaterials`, backed by a `volatile Set<String>` (copy-on-write, matching
the class's existing publication discipline for `entries`/`entriesById`).

**A favourite is a bare id, not a qualified ref DTO.** This is the one structural difference from
`rbxslicer-model`'s otherwise-identical feature, whose `FavouriteRef` is a `(libraryId, modelId)`
pair because model ids are only library-unique. A material id is global across
`DEFAULT`/`OVERRIDDEN`/`USER` — an override reuses the shadowed default's id verbatim
(`MaterialLibraryManager#rebuild`) — so there is nothing to qualify it with, and
`PreferencesMaterialFavouritesStore` writes the raw id per entry rather than JSON (no `ObjectMapper`
involved anywhere in this path, unlike `rbxslicer-model`'s stores).

`setFavourite(id, true)` refuses to favourite an id that doesn't resolve via `findById` rather than
storing a dead reference; unfavouriting never validates. Favourites are **not** `.rbxmaterial` file
content — they live entirely in `java.util.prefs` (node `/org/rbxslicer/materialfavourites`), the
same schema-versioned, index-keyed-entries pattern as `rbxslicer-model`'s two stores and
`rbxslicer-printer`/`rbxslicer-project`'s.

**A favourite survives an override round trip and is dropped only when its id truly vanishes.**
Saving an override and later resetting it both leave the id in the effective library, so the
favourite is untouched throughout. `deleteUserMaterial(id)` is the only place an id can disappear —
for a `USER`-only material — and it prunes and re-persists the favourite after `rebuild()` if
`findById(id)` is then empty.

**Nothing is pruned at load.** Unlike `ModelLibraryManager#restore()`, which prunes favourites for a
library it is dropping, this manager loads the persisted set verbatim: whether a favourite resolves
depends on which user directory the manager was pointed at (`rbxslicer.userdir.materials`, or
`null` for bundled-only, as several consumers' tests construct it), so pruning at load would
silently destroy every user material's favourite in a bundled-only manager. An unresolvable
favourite is inert — `getFavouriteMaterials()` skips it — and returns if the material does.

`MaterialLibraryManager`'s one-arg `(Path)` constructor is kept as a convenience overload
delegating to `(Path, MaterialFavouritesStore)` with `null`, because `rbxslicer-printer` and
`rbxslicer-workflow` tests call it directly; `null` keeps favourites in memory for that manager's
lifetime rather than disabling the API.

`MaterialEntry` deliberately carries **no** `favourite` field — it has no back-reference to the
manager, so it could only ever report `false`. Look favourites up on the manager.

## Reference Docs

- `RBXMATERIAL_FORMAT.md` — the `.rbxmaterial` format spec: field reference, the calibration-scalar
  semantics, the legacy `.roboxfilament` key mapping, favourites, and known limits.

## Bundled Default Materials

`src/main/resources/materials/*.rbxmaterial` + `index.json` are the default material set,
migrated once from the legacy `.roboxfilament` catalog in
`openautomaker-test-environment/env/app/openautomaker/filaments/` via
`LegacyFilamentMigrator.main(sourceDir, outputDir)`. **These files are committed to source
control** — they are not regenerated at build or run time. `index.json` exists because
classpath resources inside a jar can't be directory-listed; `MaterialLibraryManager` reads it
to know which `.rbxmaterial` files to load. If the legacy catalog changes, re-run the migrator
and commit the new output; don't hand-edit the generated files unless fixing a one-off data bug.

## Legacy Format Notes

`.roboxfilament` is a Java `Properties` file (ISO-8859-1, `\uXXXX` escapes). Three keys —
`cost_gbp_per_kg`, `default_length_m`, `filled` — were introduced in later legacy app versions
and are optional; `LegacyRoboxFilamentReader` applies the same defaults the legacy loader used
(40, 240, "no") but does so via `Properties.getProperty(key, default)`, not try/catch — the
legacy `FilamentContainer` loader relied on a `NullPointerException` from a missing key being
caught by an outer `catch (Exception)`, which silently failed the *entire file* rather than
applying the default. Don't reintroduce that pattern.

An unrecognized `material` code falls back to `MaterialType.SPC`, matching legacy behaviour.

## Testing

JUnit 5 + AssertJ. `LegacyRoboxFilamentReaderTest` fixtures live in `src/test/resources` as
real `.roboxfilament` files (including one with the optional keys omitted, to guard the
back-compat default path). `MaterialLibraryManagerTest` exercises the bundled set directly —
if the bundled count changes (re-migration), update the expected count there.

`MaterialLibraryManagerTest`'s favourites tests use a hand-rolled in-memory
`FakeMaterialFavouritesStore implements MaterialFavouritesStore` so they never touch real
`Preferences`, and include the material-specific case with no `rbxslicer-model` analog: a
favourite survives `saveUserMaterial`-then-`deleteUserMaterial` on an override, because the
bundled default resurfaces under the same id. `PreferencesMaterialFavouritesStoreTest`
round-trips against a real but throwaway `Preferences` node (`/org/rbxslicer/materialfavourites`,
removed in `@AfterEach`) — never touch the real node from a test without cleanup.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
