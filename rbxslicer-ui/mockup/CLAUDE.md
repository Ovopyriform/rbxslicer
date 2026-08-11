# rbxslicer

A desktop slicer and host for CEL Robox 3D printers, continuing the AutoMaker host CEL originally built. The companion file `rbxslicer.html` is the design target — open it in a browser to see every screen and flow this brief describes.

## What you're building

A cross-platform desktop application that:

- Discovers Robox printers on the local network (mDNS)
- Reads each printer's print head and SmartReel EPROMs to know what's loaded
- Slices STL/OBJ/3MF/AMF/STEP models into Robox-flavoured G-code
- Streams jobs to printers, monitors progress, queues subsequent prints

Multi-printer is a first-class concept. A single workspace manages any number of Robox units.

---

## Core invariants

These are the conceptual decisions baked into the mockup. Don't break them without re-reading first:

1. **Prepare and Preview are per-project.** Each project carries its own slice settings, sliced result, and visual state.
2. **Monitor and Queue are per-printer.** They reflect the printer's current job and its pending queue, regardless of what project is open.
3. **The user never picks a nozzle.** The slicer assigns nozzles per feature based on the head's reported nozzle config. The Prepare view shows the installed head; the Preview view shows the slicer's assignment.
4. **Hardware identifies itself.** Heads and SmartReels both carry EPROMs. The host reads them. The user doesn't manually configure material temps, nozzle sizes, etc.
5. **Each printer has its own projects list.** Opening a project always happens in the context of a specific printer. Projects can't float free.

---

## Domain model

Sketch — adapt to whatever ORM / store you use. These types should map closely to the UI.

```typescript
type Printer = {
  id: string;                    // 'rbx-01'
  name: string;                  // 'RBX-01'
  location: string;              // 'Workshop'
  colorTag: string;              // hex — used for the sidebar dot
  serial: string;                // 'RBXP-A4F2C9'
  ip: string;
  firmware: string;
  status: 'idle' | 'printing' | 'warn' | 'offline';
  head: Head | null;             // null when ejected
  reels: (Reel | null)[];        // length 2 — null if slot empty
  queue: PrintJob[];             // pending jobs
  activeJob: PrintJob | null;    // currently printing
  chamber: {
    lid: 'open' | 'closed';
    frontDoor: 'open' | 'closed';
    hepaHealthy: boolean;
    lastBedLevelAt: Date | null;
  };
};

type Head = {
  modelId: string;               // 'RBX01-DM'
  nozzles: { id: 1 | 2; sizeMm: number }[];  // e.g. [0.4, 0.8]
  serial: string;
  eepromVersion: string;
};

type Reel = {
  id: string;                    // 'RBX-PLA-A50001' — read from EPROM
  material: 'PLA' | 'PETG' | 'ABS' | 'TPU' | 'PETG-CF' | string;
  color: { hex: string; name: string };
  totalGrams: number;
  remainingGrams: number;        // written back to EPROM after each print
  recommendedNozzleTempC: number;
  recommendedBedTempC: number;
  costPerKg?: number;
  location:
    | { kind: 'loaded'; printerId: string; slot: 1 | 2 }
    | { kind: 'storage' }
    | { kind: 'archived' };
  lastUsedAt: Date | null;
};

type Project = {
  id: string;
  printerId: string;             // projects belong to a printer
  name: string;                  // 'spaceship_base.stl'
  modelPath: string;
  sliceSettings: SliceSettings;
  slicedGcode?: GcodeRef;        // populated after slicing
  state: 'unsaved' | 'sliced' | 'printing';
  lastOpenedAt: Date;
};

type PrintJob = {
  id: string;
  projectId: string;
  printerId: string;
  queuedAt: Date;
  startedAt?: Date;
  finishedAt?: Date;
  status: 'queued' | 'hold' | 'printing' | 'paused' | 'complete' | 'failed' | 'cancelled';
  holdReason?: string;           // e.g. "Reel swap needed: Forest Green PETG"
  layersTotal: number;
  layersDone?: number;
  estimatedDurationMs: number;
  reelsUsed: { reelId: string; grams: number }[];
};

type Profile = {
  id: string;
  name: string;                  // 'Standard 0.2'
  description: string;
  layerHeightMm: number;
  infillPct: number;
  walls: number;
  materials: string[];           // applicable material types
  isBundled: boolean;            // bundled profiles can't be edited
  lastEditedAt: Date;
};
```

---

## Information architecture

Five top-level modes, reachable from the left nav rail.

| Mode | Sidebar (220-232px) | Main content |
|------|---------------------|--------------|
| **Workspace** | Printer list. Active printer expands inline to show its open projects. | Prepare / Preview / Monitor / Queue view tabs. |
| **Library** | Smart filters, tags, collections. | Grid (default) or list view of models. |
| **Materials** | Filters by status / material / location. | Table of all registered SmartReels. |
| **History** | Time-range, status, per-printer filters. | Chronological print log grouped by day. |
| **Settings** | Nine categories. | One page per category. |

Workspace mode is the home. Switching printers in the sidebar focuses that printer's workspace and reveals its projects. Switching projects within a printer swaps the Prepare/Preview content without touching Monitor/Queue.

---

## Per-screen reference

### Workspace › Prepare

3D viewport on the left (perspective bed + model), settings panel on the right.

Settings panel sections, top to bottom:

- **Print head** — read-only display of EPROM-reported head model + nozzles. Eject head button. Help text: "Nozzle is selected automatically by the slicer."
- **SmartReels** — one card per loaded reel (max 2). Auto-populated from EPROM. Shows colour swatch, material name + EPROM badge, type, remaining grams, depletion bar.
- **Quality** — profile selector dropdown, layer-height slider.
- **Strength** — infill slider, wall-thickness slider.
- **Build** — supports toggle, adhesion dropdown, auto bed level toggle.
- **Estimate** — print time, filament weight, cost, layer count.

Empty state: dashed drop zone with "Drop a model file here", supported formats line, Import / Browse library buttons, row of 4 recent thumbnails.

### Workspace › Preview

Sliced result with a layer scrubber on the right edge.

Settings panel:

- **Color by** — segmented control: Type / Speed / Reel / Layer.
- **Legend** — coloured swatch per feature (Outer wall, Inner wall, Infill, Top/bottom, Skirt/brim, Support, Travel).
- **Nozzles** — slicer-assigned distribution. Shows each nozzle's % of moves, which features it handles, the active nozzle at the scrubbed layer, and total tool changes across the print.
- **Statistics** — total layers, total time, filament, time on current layer.
- **Reel usage** — per-reel breakdown for dual-material prints.
- **Warnings** — pre-flight checks (overhangs, thin walls, etc.).

### Workspace › Monitor

Per-printer live view. Two-column.

Left: camera feed with overlays (LIVE indicator, layer count, Z height, speed, time-of-day, light/snapshot/fullscreen icons). Scrolling G-code log below with the executing line highlighted.

Right panel:

- Now-printing card (project name + layer count)
- Big % progress with elapsed + remaining + ETA
- Temperature cards (hotend + bed) with 10-minute sparkline
- Active head card (EPROM badge + active nozzle + active reel slot)
- Filament card for the active reel
- Chamber sensors (lid, front door, HEPA filter, bed level status)
- Controls: Pause, Cancel, Skip to next layer

### Workspace › Queue

Per-printer print queue.

Currently-printing card up top in info-blue (mirrors Monitor for continuity). Below: "Up next" with draggable rows. Each row has position number, drag handle, thumbnail, name, sliced-ago timestamp, material requirement, time estimate, status pill (Ready / Hold), overflow menu.

Hold jobs explain why (e.g. "Waiting on PETG load"). Footer hint at the bottom explains queue auto-progression.

### Library

Grid or list view, controlled by a segmented toggle in the toolbar.

Card variant: thumbnail, favorite star, last-printed pill on thumbnail, file name, dimensions + file size, tag chips.

List variant: same data as a row.

Sidebar: search input; smart filters (All / Recent / Favorites / Imported today); tag rows with colour swatches; collections.

### Materials

Table of all registered SmartReels.

Columns: colour disc + name + EPROM serial; material + temperature; remaining-weight bar (turns amber low, red empty) + grams; status pill (where it lives); last used.

Sidebar: filters by status (All / Currently loaded / In storage / Empty), by material type, by printer location.

### History

Chronological list grouped by day divider.

Each row: thumbnail, file name, start time, printer + location, duration (with "of N" hint if cut short), material(s), status pill (Successful / Cancelled / Failed / Printing).

Sidebar: time-range filters, status filters (Successful / Cancelled / Failed / In progress), per-printer filters.

### Settings

Nine categories. Sidebar item active state drives which page renders.

- **Account** — avatar, name, email, sign-in method, last sign-in, app data location, storage breakdown, sign-out (destructive).
- **Printers** — list of configured printers. Each rendered as a collapsible card (one expanded by default with full settings: display name, location, colour tag, serial/IP/firmware, auto-bed-level toggle, last calibration with re-calibrate, Z-offset, installed head (read-only), SmartReel auto-load, lid-pause, HEPA filter age, remove).
- **Materials** — SmartReel auto-detect behaviours, low-reel warning threshold, EPROM-trust toggle, currency, default cost/kg, energy cost.
- **Slicer profiles** — table of bundled + user-created profiles. New / Import / Export buttons.
- **Network** — mDNS toggle + interval, detected local network info, local REST API toggle, remote-control toggle (off by default), API token with reveal/rotate.
- **Notifications** — channels (Desktop / Sound / Email digest) + event toggles (Print complete, Print failed, Reel low, Filament jam, Reel swap needed, Firmware available, HEPA due, Printer offline).
- **Appearance** — theme picker (Light / Dark / Match system), density picker, accent colour swatches, traffic-lights toggle.
- **Updates** — app version + auto-update + release channel + check-now; per-printer firmware status with Update buttons.
- **About** — version, slicer engine, license, Documentation / GitHub / Report-issue buttons, CEL trademark notice.

---

## Design tokens

Everything goes through CSS variables. Two themes via `body.dark` and `body.auto` (with `prefers-color-scheme: dark` for auto).

```
Surfaces:    --bg / --surface / --surface-2/3/4
Text:        --text / --text-2/3/4
Borders:     --border / --border-2
Brand:       --brand / --brand-hover / --brand-bg / --brand-text   (orange)
Semantic:    --info / --success / --warning / --danger             (each + -bg, -text)
Canvas:      --canvas-from / --canvas-to                           (3D viewport gradient)
Thumb:       --thumb-from / --thumb-to                             (library card gradient)
Radius:      --r-sm 6 / --r-md 8 / --r-lg 12 / --r-pill 999
```

### Conventions

- Two font weights only: 400 regular, 500 medium.
- Sentence case throughout.
- The brand orange is sparingly used: primary actions (Slice), EPROM chips, scrubber thumb on Preview, currently-doing indicators. Nothing else.

### Status colour convention

- Green (success): idle / OK / sliced / ready
- Blue (info): printing / active / loaded
- Amber (warning): needs attention / unsaved / low
- Red (danger): failed / offline / archived empty
- Gray: archived / disabled / never-printed

### Reusable component patterns in the mockup

- `.printer-card`, `.model-card`, `.hist-row`, `.queue-row`, `.reel-card`, `.head-card`
- `.pill` with `.ok / .warn / .info / .brand`
- `.badge-info / .badge-warn` for inline status badges
- `.toggle`, `.slider`, `.select` form primitives
- `.modal-backdrop / .modal` shell (used by Add Printer + unsaved-changes confirm)
- `.section-sidebar` + `.section-content` + `.section-toolbar` for Library/Materials/History/Settings
- `.settings-page` + `.settings-section` + `.settings-row` for settings forms
- `.view-toggle`, `.theme-picker`, `.color-by` segmented controls

---

## Robox protocol notes

What the original CEL Robox does — confirm against firmware before relying on any of this:

- **Discovery**: mDNS broadcast as `_robox._tcp.local`.
- **Transport**: HTTP REST + WebSocket for telemetry (AutoMaker uses this; verify port).
- **Authentication**: per-printer pairing token after manual pair. Stored in app config.
- **Head EPROM**: read on connect. Contains model ID, nozzle sizes, serial, firmware. Read-only from host.
- **Reel EPROM**: read on insertion. Contains material, colour, weight, temperatures, optionally cost. Writable for remaining-grams updates after each print.
- **Auto bed level**: 9-point probe. Triggered before each print if `lastBedLevelAt > 24h ago`.
- **HEPA filter**: host tracks replacement date (printer doesn't know).
- **Lid/door sensors**: report state via telemetry. App should offer pause-on-open behaviour.
- **Chamber heating**: some Robox models have heated chambers. Behaviour TBD.
- **Camera**: the Robox Pro has a built-in camera. Stream URL exposed via the printer's HTTP server.

---

## What the mockup wires up

JS is present and working for:

- Tab switching (Prepare/Preview/Monitor/Queue)
- Mode switching (Workspace/Library/Materials/History/Settings) via nav rail
- Printer selection from the sidebar — updates chrome title, status bar, projects panel
- Project selection within the active printer card — updates chrome file name
- Project close with **unsaved-changes confirmation modal** for `unsaved` projects
- New project creation drops into Prepare empty state
- Add Printer modal — open/close, backdrop click, Esc, manual-entry expansion, Pair → Added state
- Theme switching (Light / Dark / Match system) via CSS variable swap on `body`
- Settings page switching via sidebar item clicks
- Library grid ↔ list view toggle
- Sidebar item active state in all sections
- Generic toggle switches and segmented controls
- Color-by selector on Preview

Not wired (purely visual):

- Actual slicing
- 3D viewport interaction — the viewport is static SVG
- Real printer communication
- Queue drag-to-reorder — drag handles render but do nothing
- Search/sort/filter on Library/Materials/History
- Form submission (Add Printer modal can't actually connect)
- First-run / zero-printer onboarding

---

## Suggested implementation order

1. **Printer discovery + connection** (talk to one Robox). Until this exists, nothing else can be tested end-to-end.
2. **Per-printer state model** — store with `printersById`, `activePrinterId`, `projectsByPrinter`, `activeProjectByPrinter`. The mockup's JS gives you the shape.
3. **Sidebar + printer cards + inline projects list** — the most novel part of the IA, and where state correctness matters most.
4. **Prepare view shell** with model import + 3D render. No slicing yet.
5. **Slicer integration** — wire the slicer engine, produce Robox G-code. Material temps from reel EPROM, nozzle assignment by feature.
6. **Preview view** — load and render sliced G-code with layer scrubber + color-by.
7. **Send to printer + Monitor view** — stream G-code, receive telemetry, drive temp sparklines + progress + camera.
8. **Queue + auto-progression** — single printer, multi-job.
9. **Library + Materials + History** — local CRUD.
10. **Settings** — wire each category to actual persisted config.

---

## Open questions for the human

- **G-code dialect**: Robox uses a non-standard variant. Confirm what modifications the slicer needs.
- **Dual extrusion logic**: Mockup says "by feature type". Confirm against AutoMaker's actual behaviour, or expose as a profile setting.
- **Cloud relay**: Settings include a "Remote access" toggle. Out of scope for v1? Hide rather than disable if so.
- **Multi-printer queue assignment**: Mockup treats queues as per-printer only. Do we want smart queue distribution across idle printers later?
- **Print farm features**: Groups of printers, batch operations — out of scope until v2?
- **Profile sync**: Settings show "Export all" — local file only, or cloud sync? Depends on Account model.

---

## Not in the mockup but worth thinking about early

- **Zero-printer onboarding**. The Add Printer modal works, but a fresh user has to find it. Worth a first-run flow.
- **Empty states**: Library with no models, Materials with no reels, History with no prints, Printer with no projects (this one IS in the mockup).
- **Error states**: Printer disconnect mid-print, failed slice, unsupported file format, EPROM read failure.
- **Keyboard shortcuts**: ⌘P Prepare, ⌘N new project, ⌘K command palette. Worth wiring early.
- **Localisation**: All copy is English. Structure strings for i18n from the start.
- **Accessibility**: Some `aria-label`s in the mockup but a full audit is needed. Keyboard nav, focus management, screen reader copy.
- **Telemetry**: Opt-in usage data — what features get used, what fails.

---

## Files

- `rbxslicer.html` — the design target. Open in a browser.
- `CLAUDE.md` — this file.
