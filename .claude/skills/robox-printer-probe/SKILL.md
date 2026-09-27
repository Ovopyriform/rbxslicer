---
name: robox-printer-probe
description: Talk directly to a real Robox printer over the network (via its Root server) to inspect the raw JSON response alongside the decoded packet. Use when a parsed RX packet field looks wrong/blank/unexpected and you need ground truth from real hardware rather than a synthetic fixture — e.g. debugging PrinterIDResponse, StatusResponse, or other rbxslicer-printer RX packet parsing issues. Trigger on requests like "interrogate a printer", "check what the printer actually sends", "inspect the raw packet from a real printer", or "debug against real hardware".
---

# Robox printer probe

Runs `org.rbxslicer.printer.debug.RootProbe` (`rbxslicer-printer/src/main/java/org/rbxslicer/printer/debug/RootProbe.java`) — a small permanent CLI diagnostic that talks straight to a Root server's HTTP JSON API, bypassing `PrinterManager`/`RegisteredPrinter` entirely so nothing in our own connection/reconcile logic can mask or reshape what the printer actually sent.

It prints, in order: `whoAreYou` (confirms the address really is a Root server), `listPrinters`, the `connect` HTTP status, the **raw JSON body** from `writeData` (verbatim, before Jackson decodes anything), and finally the decoded `RoboxRxPacket.toString()`. Comparing the raw JSON to the decoded fields is the whole point — it's how the `PrinterIDResponse` colour-field bug (Root sends `printerColour` in JavaFX `Color#toString()` format, our decoder only mapped `colourHex`) got found and fixed.

## When to use this

- A parsed RX packet field is blank, garbled, or doesn't match what you'd expect from the protocol docs/legacy code, **and** a real printer is reachable on the network to test against.
- Before changing any offset/field-mapping assumption in `rbxslicer-printer/.../protocol/packet/rx/*.java`, get real captured bytes/JSON first rather than reasoning from docs or synthetic test fixtures alone — synthetic fixtures can be self-consistently wrong if they were built with the same assumptions being tested (see `PrinterIDResponseTest`'s history: a fixture built with the same offsets it was parsed with proved nothing about real firmware).
- A real capture from this tool is worth turning into a pinned test case (see `PrinterIDResponseTest.networkPathDecodesRealRootCapture` for the pattern) — copy the raw JSON output straight into a test string.

## Prerequisites

- A Robox printer reachable via a Root server on the local network (Root serves HTTP on port 8080; `whoAreYou` needs no auth).
- The Root server's PIN — **ask the user for it interactively, never guess or hardcode one.** It's a local per-device auth secret, not something to assume a default for (even though the debug app's UI form defaults to `"0000"`, that's just a placeholder, not necessarily this Root's real PIN).

## Running it

```bash
cd rbxslicer-printer
mvn exec:exec@probe -Dprobe.address=<root-ip> -Dprobe.pin=<pin>
```

Optionally override the command sent (defaults to `READ_PRINTER_ID`):

```bash
mvn exec:exec@probe -Dprobe.address=<root-ip> -Dprobe.pin=<pin> -Dprobe.command=QUERY_FIRMWARE_VERSION
```

Run with no `-D` properties (or see `RootProbe.main`'s usage message) to print the full allowed command list — it's deliberately restricted to the same read-only `PrinterManagerTestApp.INFORMATIONAL_PACKET_TYPES` allowlist the Swing debug app's Send Command panel uses (`STATUS_REQUEST`, `QUERY_FIRMWARE_VERSION`, `READ_PRINTER_ID`, `READ_HEAD_EEPROM`, `READ_REEL_0_EEPROM`, `READ_REEL_1_EEPROM`, `LIST_FILES`, `READ_SEND_FILE_REPORT`, `READ_HOURS_COUNTER`, `READ_DEBUG_DATA`, `REPORT_ERRORS`). This talks to a real, possibly production, printer — it will refuse anything outside that list rather than risk sending a write/mutate/action command (e.g. `RESET`, `FORMAT_SD_CARD`, `ABORT_PRINT`) to real hardware.

If a command you need isn't in the allowlist, widen `PrinterManagerTestApp.INFORMATIONAL_PACKET_TYPES` (package-visible, shared by both tools) deliberately and consciously — don't route around the check.

## Reading the output

- `=== whoAreYou ===` — if this fails, the address isn't a Root server (or isn't reachable). Printers have no embedded server of their own; every network path goes through a Root.
- `=== writeData(...) — raw JSON ===` — the ground truth. Compare field-by-field against the decoded output below it. A field present here but missing/blank below means the Java-side decoder (`protocol.json.CeltechPacketRegistry` mapping, or a missing `@JsonProperty` on the RX class) is dropping it — `RoboxRxPacket` is `@JsonIgnoreProperties(ignoreUnknown = true)`, so a name mismatch fails silently, no exception.
- `=== decoded ... ===` — the same `toString()` you'd see in the Swing debug app's transcript.

## After debugging

If the root cause turns out to be a decode/mapping bug (as with the colour field), fix it in the relevant RX packet class under `protocol/packet/rx/`, then fold the real captured JSON from this tool into a pinned unit test — don't leave the fix unverified by a synthetic-only fixture.
