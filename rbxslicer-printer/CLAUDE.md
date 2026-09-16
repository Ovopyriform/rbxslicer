# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-printer`.

## What This Is

Standalone Robox printer discovery + comms library. Part of the `rbxslicer-*` reimplementation (see root `/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`), consumed by `rbxslicer-ui` over the CEF Java↔JS bridge. Not part of the `openautomaker-parent` reactor. Inherits version/plugin management from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and still builds standalone from this directory, Java 25.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.printer`) is committed
and live — the real Maven build compiles under it, not just the classpath; the surefire `argLine`
already names it (`--enable-native-access=org.rbxslicer.printer,com.fazecast.jSerialComm,net.codecrete.usb`),
which only makes sense under JPMS. Full test suite (286 tests as of the last count) passes. `jSerialComm`
turned out to ship a *real* module (`com.fazecast.jSerialComm`, not automatic — verify with
`jar --describe-module` rather than trusting a manifest `Automatic-Module-Name` check alone).
`net.codecrete.usb` (JavaDoesUSB, `requires net.codecrete.usb;`) is also a real FFM-based module —
used only for hotplug attach/detach notifications (see `direct.UsbDeviceEventSource` below), never
for the enumeration itself.
`requires org.rbxslicer.material` for `MaterialType`, `java.prefs` for the
`PreferencesRegisteredPrinterStore`/`PreferencesRegisteredServerStore` persistence layer, plus
`org.apache.logging.log4j.core` (the `debug.UiLogAppender` harness extends log4j-core classes
directly). Exports the public-facing surface — top-level DTOs (`org.rbxslicer.printer`),
`manager`, `definition`, `state`, `network`, `network.discovery`, `protocol.exceptions`,
`protocol.packet.tx`/`.rx`, `protocol.domain` — since these types appear in
`IPrinterConnection`/`PrinterManager` public signatures; `debug`/`migrate`/internal protocol codec
packages stay unexported. `network` (holding `NetworkPrinterDiscoveryService`) is exported
separately from `network.discovery` (holding `ServerDiscoveryService`/`ServerManager`) — a UI
module needs both to drive the two-stage Root-then-printer discovery flow (find Root, pair it,
then its printers appear), not just the Root-discovery half. `opens` several packages to `com.fasterxml.jackson.databind`
(`org.rbxslicer.printer`, `manager`, `definition`, `protocol.json`, `network.discovery`,
`protocol.packet.rx`) — Jackson `setAccessible()`s constructors/fields even when public, so each
package it reflects into needs an explicit open; add a package here whenever a new
`@JsonCreator`-based type is introduced there (e.g. `PersistedPrinter` in `manager`).

When adding a new package, or a dependency on a JDK/third-party module, update this file's
`requires`/`exports`/`opens` and verify with a real `mvn -o compile` — IDE diagnostics can
disagree with the actual build (they did here: an IDE-only warning about
`org.rbxslicer.printer.protocol.json.PrinterServerProtocol` leaking from an exported package
turned out to be pre-existing and harmless, while a real `mvn -o compile` was what actually
caught the missing `requires java.prefs`).

## Build Commands

```bash
cd rbxslicer-printer
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # PrinterManagerTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.printer` | `DiscoveredPrinter` (JSON DTO for the bridge), `ConnectionStatus` |
| `org.rbxslicer.printer.direct` | USB/serial path: jSerialComm, VID/PID enumeration (`0x16D0`/`0x081B`), `UsbPrinterMonitor` (event-driven — triggered by JavaDoesUSB hotplug notifications via `UsbDeviceEventSource`/`JavaDoesUsbEventSource`, not a timer), `UsbPrinterConnection`, `RoboxSerialExchange` (115200 8N1 handshake) |
| `org.rbxslicer.printer.network` | Per-printer HTTP session over a Root server (`NetworkPrinterConnection`), `NetworkPrinterDiscoveryService`, scan task |
| `org.rbxslicer.printer.network.discovery` | Root-server discovery: UDP broadcast + `/api/discovery/whoareyou` (`ServerDiscoveryService`), `RootHttpClient`, `ServerManager`, heartbeat, `ServerProtocol` (multicast addr/port, HTTP port, probe/response message consts — single source of truth shared by discovery + connection). `RegisteredServerStore` / `PreferencesRegisteredServerStore` / `PersistedServer` persist the tracked Root set (including PIN — see security note on `PersistedServer`) across restarts |
| `org.rbxslicer.printer.protocol.packet.tx` / `.rx` | Robox binary packet protocol (request/response types + factories) — see `docs/robox-serial-protocol.md` in this module |
| `org.rbxslicer.printer.protocol.json` | `CommandCodec` — encodes TX/decodes RX as JSON for the network path. `CeltechCommandCodec` (legacy Root, `@class` FQCN wire format) vs `NativeCommandCodec` (future native server), selected by `PrinterServerProtocol` |
| `org.rbxslicer.printer.protocol.domain` / `.exceptions` | Shared protocol value types and exceptions |
| — | `MaterialType` lives in `rbxslicer-material` (`org.rbxslicer.material.MaterialType`), consumed here for reel EEPROM packets — see `protocol.packet.tx.WriteReel*EEPROM` / `protocol.packet.rx.ReelEEPROMDataResponse`. Its constant order is a wire contract (decoded by ordinal); see class javadoc. |
| `org.rbxslicer.printer.protocol.state` | Protocol enums: `BusyStatus`, `EEPROMState`, `HeaterMode`, `PauseStatus`, `WhyAreWeWaitingState` |
| `org.rbxslicer.printer.protocol.util` | Wire-format helpers: `EnumStringConverter`, `FixedDecimalFloatFormat`, `StringToBase64Encoder` |
| `org.rbxslicer.printer.manager` | `PrinterSubsystem` (the assembly seam a host application depends on — cascade wiring, restore ordering, app-lifetime start/stop, the dialog-scoped discovery session, and the active-printer id — see Architecture Notes below), `PrinterManager` (owns tracked-printer set, lifecycle, reconnect, active-printer id), `PrinterConnectionFactory` (builds `IPrinterConnection` per transport), `IPrinterConnection` (transport-agnostic session interface), `RegisteredPrinter`, `ConnectionType`, `PrinterStatePollService`/`PrinterStatePoll` (adaptive-rate state poll, also the sole liveness signal — no separate heartbeat service; see Architecture Notes below), `PrinterPollPolicy` (the active/idle poll-interval table), `FilamentScalarNeutraliser` (resets firmware's live filament/feed-rate multiplier packets to neutral before a job streams — see Architecture Notes below). `RegisteredPrinterStore` / `PreferencesRegisteredPrinterStore` / `PersistedPrinter` persist the tracked printer set (USB/NETWORK/VIRTUAL) across restarts — see `PrinterManager.restore`/`persistPrinters` in Architecture Notes below |
| `org.rbxslicer.printer.definition` | `RbxPrinter` (the `.rbxprinter` JSON printer hardware definition model), `RbxPrinterEdition`, `LegacyRoboxPrinterReader` (legacy `.roboxprinter` parser), `RbxPrinterCodec` (JSON read/write), `PrinterDefinitionLibrary` (loads the bundled default set; immutable — no user-override layer, unlike `rbxslicer-material`/`rbxslicer-printhead`) |
| `org.rbxslicer.printer.definition.migrate` | `LegacyPrinterMigrator` — one-time tool that converts a directory of `.roboxprinter` files to `.rbxprinter` + an `index.json`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.printer.debug` | `PrinterManagerTestApp` — Swing debug harness, `mvn exec:exec`; `UiLogAppender` |

## Architecture Notes

**Two transports behind one interface.** `IPrinterConnection` is the seam: USB (`UsbPrinterConnection`) sends binary Robox packets over a held-open serial port; network (`NetworkPrinterConnection`) POSTs JSON to a Root server's `writeData` endpoint per-call, no persistent socket. `PrinterConnectionFactory` picks the implementation and, for network, the `CommandCodec` (from `RegisteredServer.getProtocol()`).

**`PrinterSubsystem` is the assembly seam.** Any host application (`rbxslicer-ui`'s
`PrinterDiscoveryCoordinator`, `debug.PrinterManagerTestApp`) should depend on `manager.PrinterSubsystem`
rather than re-deriving the Root↔printer cascade wiring, persisted-set restore ordering, and
app-lifetime start/stop itself — those are rules of this module, not of whatever embeds it.
`PrinterSubsystem` also owns the dialog-scoped network-discovery session (`startDiscovery()`/
`stopDiscovery()`/`probe(...)`/`pairRoot(...)`/`addNetworkPrinter(...)`), including the
discovered-Root/discovered-printer snapshot merge — guarded by its own monitor so a manual
`probe()` and a concurrent scan tick can't race and silently drop one or the other. It similarly
exposes the virtual-printer add path (`printerModels()`/`addVirtualPrinter(model, displayName)`),
thin delegates onto `PrinterManager#getPrinterDefinitions`/`#connectVirtual(String, String)` — a
convenience overload of `connectVirtual(VirtualPrinterConfig)` that mints a fresh serial and
defaults to the model's first compatible head with both reels empty, for callers (a UI "add
virtual printer" form) that don't need to choose a head or reel materials themselves. It also
exposes `removePrinter(RegisteredPrinter)`, a thin delegate routing by `ConnectionType` onto
`PrinterManager#forgetNetwork`/`#forgetVirtual` — `IllegalArgumentException` for USB, since a
removed USB printer would just reappear on the next scan while plugged in; there is no
`removePrinter` counterpart for USB. A host that
needs raw `PrinterManager`/`ServerManager` access beyond that surface for its own purposes
(`PrinterManagerTestApp`'s manual test buttons, its own always-on discovery panels) may still obtain
those beans directly alongside `PrinterSubsystem` — they resolve to the same container-managed
singletons `PrinterSubsystem` wraps.

**Lifecycle asymmetry (USB vs network), owned by `PrinterManager`:**
- USB: auto-connect. `PrinterManager` subscribes to `UsbPrinterMonitor`; every discovered port is connected automatically, and reconnect on replug is automatic and event-driven — `UsbPrinterMonitor` runs one scan on `start()` (so an already-plugged-in printer is found with no event needed), then rescans on JavaDoesUSB attach/detach notifications (via `UsbDeviceEventSource`), not on a timer. If the hotplug event source fails to start (native access denied, unsupported platform), that failure is logged and no further automatic detection happens — `UsbPrinterMonitor.rescan()` is the manual fallback.
- Network: user-initiated. `PrinterManager` does not own `NetworkPrinterDiscoveryService` — that runs only while the detection UI is open, and the caller must invoke `connectNetwork(...)` explicitly (in practice, via `PrinterSubsystem`). Reconnect after a Root outage requires either the user or `ServerManager`'s Root-connected/disconnected/forgotten listener lists (`addRootConnectedListener`/`addRootDisconnectedListener`/`addRootForgottenListener` — multi-subscriber, unlike the single-slot `setOnResult` callbacks below) cascading into `PrinterManager#reconnectPrintersFromServer`/`disconnectPrintersFromServer`/`forgetPrintersFromServer`, which `PrinterSubsystem#start()` wires. All three periodic services — `ServerDiscoveryService`, `NetworkPrinterDiscoveryService`, `ServerHeartbeatService` (Root liveness — a genuinely separate concern from a printer's, see below), and `PrinterStatePollService` — support a genuine start/cancel/start cycle: `cancel()` shuts down that instance's background scheduler and `start()` creates a fresh one, so a dialog can be opened and closed repeatedly without the second `start()` throwing `RejectedExecutionException` (a real bug fixed here — `start()`/`cancel()` used to assume the scheduler was a one-shot `final` field).

**Printer polling is adaptive, and there is no separate printer heartbeat service.** `PrinterStatePollService` runs a single 1-second base tick (the finest rate `PrinterPollPolicy` produces) and, per `CONNECTED` printer, polls only once that printer's own due time has arrived — 1s while it's the panel's active printer, backing off to 5s once that printer has been continuously idle for 30s; 5s/10s (busy/idle) for every other tracked printer. `PrinterSubsystem#setActivePrinter`/`#activePrinterId` (thin delegates onto `PrinterManager`, which owns the value) are how a host reports which printer the user is actually looking at — `rbxslicer-ui`'s `PrinterPanelCoordinator` is the first real caller, but any host gets the concept for free. A successful `STATUS_REQUEST` round trip already proves a printer is alive, so liveness rides on the poll itself (`RegisteredPrinter#recordPollSuccess`/`#recordPollFailure`) rather than a dedicated probe: a printer is declared dead at 3 consecutive poll failures, or no successful poll within `max(3 × its current interval, 15s)` (the latter covers a poll that never resolves, and scales with the adaptive interval so a background-idle printer at 10s isn't declared dead early) — reported via `PrinterStatePollService#setOnResult`, which `PrinterManager` wires the same way it used to wire a separate heartbeat's result (`PrinterManager#onLivenessFailure` is still the sole owner of the disconnect decision). `IPrinterConnection#isAlive()`/`PrinterCommsChannel#isAlive()` and their three transport implementations are unused in production as a result, but were deliberately left in place — removing a method from the transport interface is a wider decision than this one. `ServerHeartbeatService`/`ServerHeartbeatTask` (Root-server liveness, `network.discovery`) are untouched by any of this — a Root has no periodic poll of its own to piggyback liveness on the way a printer's state poll provides one.

Read the class doc on `PrinterManager` before touching it — it specifies exact status transitions per event (USB reappear vs network reconnect vs heartbeat failure) and is easy to get subtly wrong by symmetric-izing the two paths.

**Threading.** `PrinterManager` mutates its tracked-printer map only under `synchronized(this)`; blocking I/O (`open()`, `close()`, `isAlive()`) runs on a daemon worker executor, and results are marshalled back via an injectable event dispatcher (a single-thread daemon executor by default in production — `rbxslicer-ui` should inject `SwingUtilities::invokeLater` instead; inline in tests). When adding a new mutation path, follow the existing pattern — synchronized mutator, `submitConnect`/`submitDisconnect`/`submitClose` helpers dispatch the blocking part off the event-dispatch thread. Don't add an unsynchronized read of `byIdentity`.

**Identity.** Printers are keyed by serial number where available (unifies the same physical printer seen over USB and network), falling back to a transport-prefixed address (`identityFor` in `PrinterManager`). USB printers have a real serial at discovery time. Network printers don't (see below) — `PrinterManager` re-keys the `byIdentity` entry once the real serial is learned post-connect (`reidentify`). If that identity collides with a printer already tracked separately (e.g. the same printer already connected via USB), the collision is logged and both entries are kept — actual USB/network coalescing (merging into one entry) isn't implemented.

**Network printers' model/edition/serial are unknown at discovery time.** The Root `listPrinters` ID (server-side: `PrinterRegistry.generate16DigitID()`) is an opaque per-session connection handle, not a hardware code — `NetworkPrinterScanTask.parseNetworkPrinter` leaves `model`/`edition` blank and uses the ID as a placeholder serial/identity, with the Root server's own name/version standing in for `friendlyName`/`firmwareVersion`. USB printers already have real values at discovery (`UsbPrinterScanTask` reads `PRINTER_ID` before registering). For network printers, `PrinterManager.submitConnect` queries `READ_PRINTER_ID` over the connection immediately after `open()` succeeds, then updates `RegisteredPrinter`'s info/definition/identity with the real device model, edition, serial, firmware version, and friendly name before flipping status to `CONNECTED`. Best-effort — a failed read leaves the printer connected with discovery-time placeholders rather than failing the connect.

**Hardware definitions.** `PrinterManager` resolves each `RegisteredPrinter`'s `RbxPrinter` hardware definition from `DiscoveredPrinter.getModel()` (e.g. `"RBX01"`, matched case-insensitively — see `PrinterDefinitionLibrary`) via an injected `PrinterDefinitionLibrary`. `src/main/resources/printerdefinitions/*.rbxprinter` + `index.json` are the bundled default set, migrated once from the legacy `.roboxprinter` catalog in `openautomaker-test-environment/env/app/openautomaker/printers/` via `LegacyPrinterMigrator.main(sourceDir, outputDir)`. **These files are committed to source control** — not regenerated at build or run time. Unlike the material/print-head libraries, there is no user-override layer; if the legacy catalog changes, re-run the migrator and commit the new output. See `RBXPRINTER_FORMAT.md` for the full field reference, the legacy `.roboxprinter` key mapping, and known limits.

**DI.** avaje-inject (compile-time codegen, not Guice — see root CLAUDE.md's "Key Technology"). `PrinterManager`, `PrinterDefinitionLibrary`, and `PrinterSubsystem` carry `@Singleton` directly (`PrinterManager`'s 6-arg production constructor and `PrinterSubsystem`'s sole constructor also carry `@Inject`, the former disambiguating it from its convenience overload). Everything else this module provides — `UsbPrinterMonitor`, `PrinterConnectionFactory`, `ServerManager`, `ServerDiscoveryService`, `NetworkPrinterDiscoveryService`, and the `RegisteredPrinterStore`/`RegisteredServerStore` implementations — takes an `ObjectMapper` or a lambda and so is wired via `@Bean` methods on `PrinterInjectFactory` (`org.rbxslicer.printer.manager`), which holds the one shared `ObjectMapper` for the module (`PrinterConnectionFactory` moved to a `@Bean` for exactly this reason — a bare `@Singleton` on its public no-arg constructor would have given it its own `ObjectMapper` instead of the module's shared one). `MaterialLibraryManager`/`PrintHeadLibraryManager` beans arrive transitively from `rbxslicer-material`/`rbxslicer-printhead`'s own generated modules. `module-info.java` carries `requires io.avaje.inject;` and `provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.printer.PrinterModule;` (the generated class — verify its name off a real `mvn compile` rather than assuming, per the pattern below). Keep new classes constructor-injected with no static state. `UsbPrinterMonitor` specifically **must** stay a singleton bean: its `JavaDoesUsbEventSource` registers against JavaDoesUSB's `Usb.setOnDeviceConnected`/`setOnDeviceDisconnected`, which are static, process-global, single-handler registrations — a second instance would silently steal the first's handlers.

**JSON boundary.** `DiscoveredPrinter` field names are serialized directly, intended for the CEF bridge to `rbxslicer-ui` — but no JS consumer is wired up yet, so this is not a settled contract. Don't treat field names as frozen or avoid renaming on that basis.

**Persistence.** `PrinterManager`/`ServerManager` each take an optional store (`RegisteredPrinterStore`/`RegisteredServerStore`; `null` disables persistence, matching the `MaterialLibraryManager(null)`-style convention elsewhere). `persistPrinters()`/`persistServers()` snapshot the tracked set after every membership-changing mutation (add/remove, or a network printer's identity being finalized via `reidentify`) — not on status-only transitions (heartbeat, disconnect). `restore(...)` (call once, before `start()`) re-adds each persisted entry `DISCONNECTED`: USB gets a real not-yet-opened connection (the USB monitor reconnects it if still plugged in); VIRTUAL reconnects immediately via `connectVirtual` (no hardware to wait for); NETWORK is restored *detached* — `RegisteredPrinter`'s `channel` field is nullable specifically for this case (no connection can be built without a live Root) — and is adopted by `reconnectPrintersFromServer` once its owning Root reconnects. The Root's PIN is persisted in plain text (`PersistedServer`) — an accepted trade-off for auto-reconnect; never log it.

**Filament-scalar neutralisation contract.** `rbxslicer-workflow`'s slice pipeline now bakes a
material's `filamentMultiplier`/`feedRateMultiplier` directly into the sliced gcode (see that
module's `SLICE_WORKFLOW.md`). Robox firmware independently applies its own copy of those same
scalars to every E/D and F word it parses, auto-loaded from the reel EEPROM whenever a reel or head
EEPROM appears, whenever the host writes a reel EEPROM, and at job end/abort — see
`FilamentScalarNeutraliser`'s javadoc for the exact firmware citations. **Whatever streams a job to
a printer must call `FilamentScalarNeutraliser.neutralise(...)` immediately before streaming, after
any reel/head EEPROM interaction**, or the multiplier applies twice (firmware's own reel-loaded
value on top of the value already baked into the gcode). No print-submission path exists in this
module yet, so nothing calls it today — this is the contract such a path must follow when it lands,
not something enforced automatically.

## Testing

JUnit 5 + Mockito + AssertJ. `PrinterConnectionFactory` is the primary seam for testing `PrinterManager` — inject a factory returning mock `IPrinterConnection`s rather than touching real hardware/network. `PrinterManager` has a package-visible test constructor (inline executor + dispatcher, synchronous) plus package-visible `onUsbDiscovery`/`onLivenessFailure` for driving scenarios synchronously, with no scheduler thread involved; a further overload adds `MaterialLibraryManager`/`RegisteredPrinterStore` for persistence tests (see `PrinterManagerPersistenceTest`). `ServerManager` similarly has a package-visible test constructor taking `RegisteredServerStore` (see `ServerManagerPersistenceTest`). `PrinterSubsystemTest` mocks all six of `PrinterSubsystem`'s constructor collaborators (`PrinterManager`/`ServerManager`/both discovery services/both stores are all mockable concrete classes) rather than assembling real test instances of both managers at once — their package-visible test constructors live in different packages (`org.rbxslicer.printer.manager` vs `.network.discovery`), so no single test class can reach both; it also has a deterministic regression test for the probe/scan-tick merge race (`probe_scanResultLandingDuringTheProbeCall_neitherIsLost`) that reproduces the exact interleaving by firing the "concurrent" scan result from inside the mocked `probe()` call, rather than relying on real thread timing. `ServerDiscoveryServiceRestartTest`/`NetworkPrinterDiscoveryServiceRestartTest` are mirrored by `ServerHeartbeatServiceRestartTest`/`PrinterStatePollServiceRestartTest`, each using a package-visible period-override constructor so the restart cycle can be pinned in ~1s instead of waiting out the real 5s/1s periods. `PrinterStatePollServiceTest` covers the adaptive scheduling and liveness-detection logic itself (as opposed to the restart-cycle mechanics `PrinterStatePollServiceRestartTest` covers): a package-visible `tick()` plus a full test constructor (fake `activeIdentity`/clock suppliers) drives one tick at a time deterministically, with `markRunningForTest()` as the seam that lets `tick()` be called without a real `start()`/scheduler. `PrinterPollPolicyTest` pins the active/idle interval table as a pure function, independent of any scheduling. `Preferences`-backed store tests use a real (but throwaway) `Preferences` node, removed in `@AfterEach` — never touch the real `/org/rbxslicer/printers` or `/org/rbxslicer/servers` nodes from a test without cleaning up. Surefire runs with `--enable-native-access=org.rbxslicer.printer,com.fazecast.jSerialComm` for jSerialComm (named modules, not `ALL-UNNAMED` — see JPMS status above).

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER` field, `@JsonCreator`/`@JsonProperty` for Jackson types). No `I`/`A` prefix convention observed here beyond `IPrinterConnection` — match whatever the immediate package already does.

## Reference Docs

- `RBXPRINTER_FORMAT.md` — the `.rbxprinter` printer hardware definition format spec: field
  reference, model resolution, the legacy `.roboxprinter` key mapping, and known limits.
- `docs/robox-serial-protocol.md` — Robox wire protocol reference underpinning
  `.../protocol/*`.
