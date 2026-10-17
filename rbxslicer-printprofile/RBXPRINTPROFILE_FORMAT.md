# The `.rbxprintprofile` Format

JSON, UTF-8. One print profile per file, keyed by `(headType, id)` — see "Why a two-part key"
below. Migrated once from the legacy `.roboxprofile` catalog; see `PORTING_LEDGER.md` for every
defect fixed along the way.

## Shape

```json
{
  "id": "base",
  "name": "RBX01-SM Base",
  "headType": "RBX01-SM",
  "settings": {
    "layer_height": 0.2,
    "wall_line_count": 3,
    "z_seam_type": "sharpest_corner",
    "adhesion_type": "skirt"
  },
  "extruderSettings": [
    { "cool_min_speed": 8.0 },
    { "cool_min_speed": 8.0 }
  ],
  "roboxSettings": {
    "ejectionVolume": [0.8, 0.8],
    "partialBMinimum": [50, 50],
    "firstLayerNozzle": 0,
    "maxClosesBeforeNozzleReselect": 10
  }
}
```

- **`settings`** — global Cura settings, keyed by Cura's own setting id (not a legacy Robox
  name — see "Cura-native keys" below), JSON-native typed (`Double`/`Integer`/`Boolean`/`String`
  per `CuraSettingDefinition.type()`). In a quality delta, an entry whose value is JSON `null`
  means "remove this key from the base" when resolved by `ProfileResolver` — not "unset".
- **`extruderSettings`** — index-positional, one object per extruder (`extruderSettings[0]` is
  extruder 0). Empty for single-extruder heads with no per-extruder overrides. Mirrors how the
  legacy `Cura4PlusConfigConvertor` split a colon-separated value (`ejectionVolume=0.8:0.8`) into
  per-nozzle Cura definition files.
- **`roboxSettings`** — settings with no Cura counterpart at all, consumed directly by
  `rbxslicer-postprocessor` via `PostProcessorSettingsAdapter`. Never emitted into a Cura config.
  `ejectionVolume` and `partialBMinimum` are per-nozzle: a list on the two-nozzle valved heads, a bare
  number on the single-nozzle unvalved ones (`RBXDV-S1`/`S3`) — both shapes are valid and must agree on
  nozzle count (a bare number counts as one). Until `rbxslicer-workflow` W-19 the validator and the
  post-processor adapter accepted only the list form, so those two heads could not be sliced.
  `firstLayerNozzle` is a 0-indexed **Robox nozzle index** (`0` to `ejectionVolume`'s
  length/1-for-a-scalar minus one) — not a Cura extruder index; the two vocabularies can diverge,
  e.g. `RBX01-SM` has two physical nozzles (valid `firstLayerNozzle`: `0`/`1`) sharing a single
  Cura extruder (`machine_extruder_count: 1`, so every `*_extruder_nr` in `settings` must be `0`).
  `ProfileValidator` range-checks both separately.

## Base + quality delta

A head's `base` profile (`id == "base"`, the reserved constant
`RbxPrintProfile.BASE_PROFILE_ID`) carries the head's full setting set. `draft`/`normal`/`fine`
(or a user's custom id) are deltas — only the keys that differ from base. `ProfileResolver.resolve`
merges a delta onto its base: present values overwrite or add, an explicit `null` removes, keys
the delta doesn't mention are untouched. An empty delta (the legacy `Normal.roboxprofile` case —
5 lines of pure metadata) resolves to exactly the base.

This is a second, orthogonal inheritance axis on top of the bundled/user override
`PrintProfileLibraryManager` already applies (base and delta can each independently be a bundled
default or a user override) — see that class's javadoc.

## Why a two-part key

`MaterialLibraryManager`/`PrintHeadLibraryManager` key everything on a single id and use it
verbatim as the filename. A profile's identity has a second dimension — the same `"draft"` id
exists once per head type — so `PrintProfileLibraryManager` keys on `(headType, id)` instead, and
lays out one directory per head: `<root>/<headType>/<id>.rbxprintprofile`.

## Cura-native keys, not the legacy Robox vocabulary

The legacy `.roboxprofile` format stored settings under Robox-invented key names
(`perimeterExtrusionWidth_mm`, `fillDensity_normalised`, …) and translated them to Cura's own
setting ids through `slicermapping.dat`'s mini expression DSL (`: * / [ ? ->`) at slice time. That
DSL is **not** carried forward — `.rbxprintprofile` stores Cura's own setting ids directly
(`wall_line_width`, `infill_sparse_density`, …). This was a deliberate choice, not an
accident of the port:

- Of the 89 legacy setting keys the shipped profiles actually used, only 44 mapped 1:1 to a Cura
  key and 6 more fanned out to several — the other 39 were either derived expressions or,
  worse, **orphaned**: read by nothing in `slicermapping.dat`'s `CURA_5` block, so the value in
  the profile file was silently discarded and CuraEngine's own default applied instead. See
  `PORTING_LEDGER.md` for the full defect list this uncovered (two typos, a dead duplicate key,
  one Cura setting id that doesn't exist anywhere, and ~15 keys re-expressed under their real
  Cura name).
- Storing Cura's own ids makes the whole "orphaned key" defect class structurally impossible —
  `CuraSettingSchemaTest.everyBundledProfileSettingKeyIsKnownToTheSchema` fails the build if any
  bundled profile ever sets a key the real Cura schema doesn't recognise.
- 211 of `slicermapping.dat`'s 241 `CURA_5` mappings were pure renames or fan-outs — retiring the
  whole DSL for a one-time migration cost (`LegacyProfileMigrator`, confined to the `migrate`
  package, never run at build time) was a better trade than carrying a permanent runtime
  translation layer forward.

A handful of Cura settings are still computed rather than stored literally in a resolved
profile — see `CuraConfigEmitter`'s javadoc for the ~4 explicit derivations this format still
needs at resolve time (mostly layer-count-to-mm multiplications that used to live inline in the
DSL).

## Why Cura 5 only

The legacy catalog shipped parallel `Cura4/` and `Cura5/` trees. `slicermapping.dat`'s `CURA_5`
mapping block (241 entries) is a strict superset of `CURA_4`'s (118 entries) — the only two
`CURA_4`-only keys (`support_infill_angle`, `support_minimal_diameter`) both survive in `CURA_5`
under upstream's renamed ids (`support_infill_angles`, `support_tower_maximum_supported_diameter`),
and neither is set by any shipped profile. Migrating only `Cura5/` loses nothing.

## Distilled Cura schema

`CuraSettingSchema` loads `/printprofiles/schema/cura-settings.json` — every setting Cura itself
understands (736 entries: `id`, `type`, `unit`, `defaultValue`, `label`, `description`,
`category`, `perExtruder`, `minimumValue`, `maximumValue`, `options`), flattened from Cura's own
nested `fdmprinter.def.json`/`fdmextruder.def.json` category tree by
`org.rbxslicer.printprofile.migrate.CuraSchemaDistiller` (one-time, not run at build time, output
committed — same contract as `LegacyProfileMigrator`). Source the two `.def.json` files from a
built `rbxslicer-curaengine` natives distribution
(`target/dist/curaengine/<classifier>/definitions/`) — Cura's genuine upstream `cura_resources`
copy — **not** from `openautomaker-test-environment`'s `Cura5/` tree, which
`rbxslicer-curaengine/CLAUDE.md` documents as a hand-modified fork (`setting_version` edited,
`author` changed to `"Unknown"`; confirmed independently here too — it lacks
`filter_out_tiny_gaps`, same as upstream, but for a different reason: neither ever had it as a
real setting, see `PORTING_LEDGER.md`).

`minimum_value`/`maximum_value` are sometimes Python formula strings referencing other settings
(e.g. `"math.sqrt(machine_max_feedrate_x ** 2 + machine_max_feedrate_y ** 2)"`) rather than a
plain number — these are dropped (left `null`) rather than evaluated; no Python evaluator ships
here. `CuraSchemaDistiller.distill()` reports the drop count.

## `.rbxprinthead` field-name pitfall

`RbxPrintHead.getZReductionMm()` needed an explicit `@JsonProperty` because Jackson's getter-name
mangling collapses a leading two-capital run. `.rbxprintprofile` doesn't have this problem — Cura
key names live as map *entries* (`settings.get("z_seam_type")`), not as Java field/getter names,
so there's nothing for Jackson's bean-introspection heuristics to mangle. The one real trap in
this format was the mirror image: `RbxPrintProfile.isBaseProfile()`, a derived boolean with no
backing field, was picked up by Jackson's bean introspection as a phantom `"baseProfile"` JSON
property until marked `@JsonIgnore` — any future `isXxx()`/`getXxx()` convenience method on this
class needs the same treatment unless it's meant to serialize.
