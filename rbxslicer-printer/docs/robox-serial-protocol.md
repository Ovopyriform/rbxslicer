# Robox Serial Protocol

Extracted from `openautomaker-base/src/main/java/celtech/roboxbase/comms/`, cross-checked against
the firmware source of truth in the sibling `Robox-Firmware` repo (`src/command.c`,
`src/command.h`, `doc/usb_protocol.md`).

Firmware-version-aware: packet sizes vary by firmware version (v699, v701, v724, v740, v741, v768).

---

## Transport Layer

| Parameter | Value |
|---|---|
| Interface | USB CDC (virtual serial) via JSerialComm |
| Baud rate | 115200 |
| Data bits | 8 |
| Parity | None |
| Stop bits | 1 |
| Flow control | Disabled |
| Read timeout | 5000 ms (`TIMEOUT_READ_SEMI_BLOCKING`) |
| Charset | US-ASCII |
| Wire CRC | **None** — `CRC16` class exists but is unused; relies on USB integrity |

---

## Frame Structure

### TX Frame (host → printer)

```
[1 byte cmd] [8-hex seq# if DATA_FILE_CHUNK or END_OF_DATA_FILE] [4-hex len if EXECUTE_GCODE or END_OF_DATA_FILE] [ASCII payload...]
```

- **cmd**: 1 byte, MSB = 0 (cmd < 0x80)
- **seq#**: 8-char upper-case ASCII hex, present on `DATA_FILE_CHUNK` and `END_OF_DATA_FILE` only
- **len**: 4-char upper-case ASCII hex byte count of payload, present on `EXECUTE_GCODE` and `END_OF_DATA_FILE` only
- **payload**: ASCII; floats encoded via `FixedDecimalFloatFormat` (8 chars, space-padded left, UK locale, `.` decimal)

`WriteHeadEEPROM` (0xA0) and `WriteReel0/1EEPROM` (0xA2/0xA4) prefix their EEPROM blob with `"00C0"` before the payload. This is really the firmware's general `addr[2 hex]` + `len[2 hex]` write header (`addr=0x00`, `len=0xC0`=192) — a full-EEPROM write starting at offset 0. Firmware caps a single write at 255 bytes (`len` is 2 hex digits) anywhere within the 192-byte (`0xC0`) virtual EEPROM address space; these classes only ever perform the full 192-byte write.

### RX Frame (printer → host)

```
[1 byte cmd, MSB=1] [optional ASCII-hex length field] [payload...]
```

Host reads:
1. Read 1 byte (cmd).
2. If packet type has a length field: read ASCII-hex length (4 bytes for `GCODE_RESPONSE`, 2 bytes for `LIST_FILES_RESPONSE`), then read that many payload bytes.
3. Else: read fixed payload length declared by the RX class (firmware-dependent).

**Validation**: `RoboxRxPacketFactory` asserts `(cmd & 0x80) != 0`, else `InvalidCommandByteException`. Unknown cmd → `UnknownPacketTypeException`.

---

## TX Commands (host → printer)

All cmd bytes have MSB=0.

| Cmd | Name | Payload | Notes |
|---|---|---|---|
| 0xB0 | STATUS_REQUEST | 0 | Polled every ~1000 ms |
| 0x95 | EXECUTE_GCODE | variable | 4-hex len prefix |
| 0x90 | START_OF_DATA_FILE | variable | job ID + filename |
| 0x97 | SEND_PRINT_FILE_START | 16 | job ID |
| 0x91 | DATA_FILE_CHUNK | fixed + seq# | 8-hex seq# prefix |
| 0x92 | END_OF_DATA_FILE | variable + seq# + len | both seq# and len fields |
| 0x94 | INITIATE_PRINT | 16 | job ID |
| 0xFF | ABORT_PRINT | 0 | |
| 0x98 | PAUSE_RESUME_PRINT | 1 | `"1"` = pause, `"0"` = resume |
| 0xB3 | REPORT_ERRORS | 0 | polled alongside STATUS_REQUEST |
| 0xC0 | RESET_ERRORS | 0 | |
| 0xB4 | QUERY_FIRMWARE_VERSION | 0 | |
| 0x8F | UPDATE_FIRMWARE | 16 | id of a firmware file already transferred to SD card (see Firmware Update Flow below) — **not** the image itself |
| 0xC1 | WRITE_PRINTER_ID | 256 | see `PrinterIDDataStructure` |
| 0xB2 | READ_PRINTER_ID | 0 | |
| 0xA0 | WRITE_HEAD_EEPROM | 192 | prefixed `"00C0"` |
| 0xA1 | READ_HEAD_EEPROM | 0 | |
| 0xA2 | WRITE_REEL_0_EEPROM | 192 | prefixed `"00C0"` |
| 0xA3 | READ_REEL_0_EEPROM | 0 | |
| 0xA4 | WRITE_REEL_1_EEPROM | 192 | prefixed `"00C0"` |
| 0xA5 | READ_REEL_1_EEPROM | 0 | |
| 0xF8 | FORMAT_HEAD_EEPROM | 0 | |
| 0xF9 | FORMAT_REEL_0_EEPROM | 0 | |
| 0xFA | FORMAT_REEL_1_EEPROM | 0 | |
| 0xC2 | SET_AMBIENT_LED_COLOUR | 6 | RRGGBB ASCII hex |
| 0xC5 | SET_REEL_LED_COLOUR | 6 | RRGGBB ASCII hex — firmware calls this `COMMAND_BUTTON_LED`; same byte/payload, controls the front-panel button LED, not a reel LED |
| 0xC3 | SET_TEMPERATURES | 56 | 7 × 8-char floats: nozzle0Tgt, nozzle0FL, nozzle1Tgt, nozzle1FL, bedTgt, bedFL, ambientTgt |
| 0xC7 | SET_E_FEED_RATE_MULTIPLIER | 8 | 1 float |
| 0xC4 | SET_D_FEED_RATE_MULTIPLIER | 8 | 1 float |
| 0xC8 | SET_E_FILAMENT_INFO | 16 | diameter + multiplier |
| 0xC9 | SET_D_FILAMENT_INFO | 16 | diameter + multiplier |
| 0x96 | LIST_FILES | 0 | |
| 0x93 | READ_SEND_FILE_REPORT | 0 | |
| 0xB6 | READ_HOURS_COUNTER | 0 | |
| 0xFC | READ_DEBUG_DATA | 0 | |
| 0xBB | SHOW_SD_CARD_STATE | 0 | not previously in this doc/library |
| 0xC6 | WRITE_HOURS_COUNTER | 8 | raw bytes written to flash; not previously in this doc/library |
| 0xCA | SET_HEAD_POWER | 1 | `"1"`/`"0"`; not previously in this doc/library |
| 0xF0 | MEMORY_RW | variable | `addr[8 hex]` + `len[4 hex]` (hex *characters*, i.e. `len/2` bytes) + hex data; unrestricted debug read/write of any 32-bit address — not previously in this doc/library |
| 0xFB | READ_BENS_INFO | 0 | ad hoc debug dump, format changes freely; not previously in this doc/library, and its response (`0xFB`, free-form ASCII, no length field) is **not synchronously framable** by this library's read loop — see `RoboxSerialExchange` |
| 0xFD | RESET | 0 | board resets after the ack finishes transmitting; no further reply. Not previously in this doc/library |
| 0xFE | FORMAT_SD_CARD | 0 | not previously in this doc/library |

---

## RX Responses (printer → host)

All cmd bytes have MSB=1.

| Cmd | Name | Size (bytes) | Notes |
|---|---|---|---|
| 0xE1 | STATUS_RESPONSE | 211–222 | firmware-dependent (see below) |
| 0xE4 | FIRMWARE_RESPONSE | 9 | 1 cmd + 8 ASCII; first char stripped, remainder parsed as float |
| 0xE3 | ACK_WITH_ERRORS | 34 or 66 | error bitmap; 33 B (<fw741) or 65 B (≥fw741) |
| 0xE5 | PRINTER_ID_RESPONSE | 257 | `PrinterIDDataStructure` |
| 0xE2 | HEAD_EEPROM_DATA | 193 | |
| 0xE6 | REEL_0_EEPROM_DATA | 193 | |
| 0xE8 | REEL_1_EEPROM_DATA | 193 | |
| 0xE7 | GCODE_RESPONSE | variable | 4-hex len prefix |
| 0xE0 | LIST_FILES_RESPONSE | variable | 2-hex count + 16 bytes per entry |
| 0xE9 | SEND_FILE | 25 | 1 cmd + 16-byte file ID + 8-hex expected seq# |
| 0xEA | HOURS_COUNTER | 9 | |
| 0xEF | DEBUG_DATA | 257 | bitmap |
| 0xEB | SD_CARD_STATE | 2 | 1 cmd + 1 char: `'1'`=card absent, `'0'`=present. Not previously in this doc/library |
| 0xF0 | MEMORY_RW | 257 | 1 cmd + 256 hex chars = 128 bytes read back from the target address. Not previously in this doc/library |
| 0xFB | BENS_INFO | variable | free-form ASCII debug text, no length field, format changes freely — not a stable interface and not synchronously framable. Not previously in this doc/library |

---

## Payload Layouts

### STATUS_RESPONSE (0xE1)

Size varies by firmware: 211 (v699), 212 (v701), 213 (v724), 221 (v740), 222 (v768+).

Fields (v740, offsets after cmd byte):

```
runningPrintJobID           [16]  ASCII
printJobLineNumberHex        [8]  ASCII hex
pauseStatus                  [1]  enum (see Enums)
busyStatus                   [1]  enum
xSwitchState                 [1]
ySwitchState                 [1]
zSwitchState                 [1]
filamentESwitchState         [1]
filamentDSwitchState         [1]
nozzleSwitchState            [1]
lidSwitchState               [1]
ejectSwitchState             [1]
eIndexWheelState             [1]
dIndexWheelState             [1]
topZSwitchState              [1]
extruderEPresent             [1]
extruderDPresent             [1]
nozzleHeater0Mode            [1]
nozzleHeater1Mode            [1]
bedHeaterMode                [1]
nozzle0Temperature           [8]  float
nozzle0TargetTemp            [8]  float
nozzle0FirstLayerTargetTemp  [8]  float
nozzle1Temperature           [8]  float
nozzle1TargetTemp            [8]  float
nozzle1FirstLayerTargetTemp  [8]  float
bedTemperature               [8]  float
bedTargetTemperature         [8]  float
bedFirstLayerTargetTemp      [8]  float
ambientTemperature           [8]  float
ambientTargetTemperature     [8]  float
headFanOn                    [1]
... (axis positions, filament state, whyWaiting, SD-present, headPowerOn)
```

### PRINTER_ID (0xE5, 257 bytes)

```
cmd                    [1]
model                  [5]
edition                [2]
weekOfManufacture      [2]
yearOfManufacture      [2]
poNumber               [7]
serialNumber           [4]
checkByte              [1]  UPS Mod-10 of concatenated ID fields
electronicsVersion     [1]
firstPad              [40]
printerFriendlyName  [100]  base64
secondPad             [86]
colour                 [6]  RRGGBB hex
```

### HEAD_EEPROM (0xE2, 193 bytes)

```
cmd                  [1]
headTypeCode        [16]
serial              [24]
maxTemp              [8]  float
thermistorBeta       [8]  float
thermistorTCal       [8]  float
nozzle0XOffset       [8]  float
nozzle0YOffset       [8]  float
nozzle0ZOffset       [8]  float
nozzle0BOffset       [8]  float
filament0ID          [8]
filament1ID          [8]
nozzle1XOffset       [8]  float
nozzle1YOffset       [8]  float
nozzle1ZOffset       [8]  float
nozzle1BOffset       [8]  float
spare               [24]
lastFilamentTemp1    [8]  float
lastFilamentTemp0    [8]  float
hourCounter          [8]  float
```

### REEL_EEPROM (0xE6/0xE8, 193 bytes)

```
filamentID          [16]
displayColour        [6]  RRGGBB hex
colourPad           [18]
firstLayerNozzleTemp [8]  float
nozzleTemp           [8]  float
firstLayerBedTemp    [8]  float
bedTemp              [8]  float
ambientTemp          [8]  float
filamentDiameter     [8]  float
filamentMultiplier   [8]  float
feedRateMultiplier   [8]  float
friendlyName        [40]  base64
materialType         [1]
...padding...
remainingFilament    [8]  float
```

### ACK_WITH_ERRORS (0xE3)

Payload = 64 ASCII `'0'`/`'1'` characters, bit position 0 first (firmware < v741 sent only the
first 32 bits, giving a 33-byte wire packet; ≥ v741 sends the full 64-bit mask, 65 bytes).
`AckResponse.populatePacket` decodes byte at offset N (1-based on the wire, 0-based logical
position N-1) via `(byteData[N] & 1) > 0`. Position N active means `FirmwareError` with
`bytePosition == N` is active. Table below is firmware's `command.h` `ERROR_*` ordering
(0–41), cross-checked against `FirmwareError.java`, which matches exactly:

| Pos | Error | Pos | Error |
|---|---|---|---|
| 0 | SD_CARD | 21 | HEAD_POWER_OVERTEMP |
| 1 | CHUNK_SEQUENCE | 22 | BED_THERMISTOR |
| 2 | FILE_TOO_LARGE | 23 | NOZZLE0_THERMISTOR |
| 3 | GCODE_LINE_TOO_LONG | 24 | NOZZLE1_THERMISTOR |
| 4 | USB_RX | 25 | B_POSITION_LOST |
| 5 | USB_TX | 26 | E_LOAD_ERROR |
| 6 | BAD_COMMAND | 27 | D_LOAD_ERROR |
| 7 | HEAD_EEPROM | 28 | E_UNLOAD_ERROR |
| 8 | BAD_FIRMWARE_FILE | 29 | D_UNLOAD_ERROR |
| 9 | FLASH_CHECKSUM | 30 | POWEROFF_WHILST_HOT |
| 10 | GCODE_BUFFER_OVERRUN | 31 | E_NO_FILAMENT |
| 11 | FILE_READ_CLOBBERED | 32 | D_NO_FILAMENT |
| 12 | MAX_GANTRY_ADJUSTMENT | 33 | B_POSITION_WARNING |
| 13 | REEL0_EEPROM | 34 | HEAD_SHORTED |
| 14 | E_FILAMENT_SLIP | 35 | X_DRIVER |
| 15 | D_FILAMENT_SLIP | 36 | Y_DRIVER |
| 16 | NOZZLE_FLUSH_NEEDED | 37 | ZA_DRIVER |
| 17 | Z_TOP_SWITCH | 38 | ZB_DRIVER |
| 18 | B_STUCK | 39 | E_DRIVER |
| 19 | REEL1_EEPROM | 40 | D_DRIVER |
| 20 | HEAD_POWER_EEPROM | 41 | BED_TEMPERATURE_DROOP |

---

## Request / Response Flow

- Strict 1:1 request-response, synchronous per command
- `AsyncWriteThread` queue: 50 slots max, 30 s poll timeout, 1 retry max
- Shutdown via `poisonedPill` sentinel
- Every non-data command returns typed response OR `ACK_WITH_ERRORS` (0xE3) if firmware flagged errors
- Poll loop: STATUS_REQUEST (0xB0) then REPORT_ERRORS (0xB3) each tick while `CONNECTED`

---

## Connection State Machine

```
FOUND
  └─► CHECKING_FIRMWARE    (QUERY_FIRMWARE_VERSION 0xB4)
        └─► CHECKING_ID    (READ_PRINTER_ID 0xB2)
              ├─► RESETTING_ID    (WRITE_PRINTER_ID 0xC1, if ID invalid)
              └─► DETERMINING_PRINTER_STATUS
                    └─► CONNECTED    (poll STATUS_REQUEST + REPORT_ERRORS)
                          └─► SHUTTING_DOWN    (3 consecutive poll failures)
                                └─► DISCONNECTED
```

Source: `CommandInterface.run()`, `RoboxCommsState.java`.

---

## Error Handling

| Level | Condition | Response |
|---|---|---|
| Transport | Read timeout (5 s) or `SerialPortException` | Disconnect |
| Frame | RX byte with MSB clear | `InvalidCommandByteException` |
| Frame | Unknown cmd byte | `UnknownPacketTypeException` |
| Application | `ACK_WITH_ERRORS` received | Parse bitmap, call `RESET_ERRORS` (0xC0) after handling |
| Application | 3 consecutive STATUS_REQUEST failures | `SHUTTING_DOWN` → `DISCONNECTED` |
| Application | Printer ID integrity | UPS Mod-10 `checkByte` validated at app layer |

---

## Firmware Behaviour Notes

Not previously documented here; relevant to callers of this library.

- **GCode/Robox mode auto-detect.** The firmware stream is auto-detected byte by byte: any byte
  `>= 0x80` is a Robox command; plain ASCII (`< 0x80`) is treated as raw GCode text (Pronterface
  dialect). The *first* byte `>= 0x80` seen on a connection latches Robox mode for the rest of the
  session (until reset) — this library always opens with a Robox command, so this is transparent,
  but a stray raw-GCode write before the first Robox command would keep the port in GCode mode.
- **USB requires 24V power.** The board does not present a USB CDC connection at all unless the
  24V motor supply (`VMOT`) is present, or the front-panel button was held at power-up. A printer
  plugged in over USB but not powered on will not enumerate — this is a hardware gate, not a
  software timeout, and is relevant to discovery/enumeration behaviour.
- **`REPORT_ERRORS` (0xB3) resets an "Automaker connected" watchdog.** Firmware considers the host
  disconnected if no error report has been requested within 5 s (`AUTOMAKER_TIMEOUT`), which
  changes which error bits are allowed to pause a running print (`ERROR_PAUSE_MASK_AM` is only
  excluded from pause-triggering while connected). The existing poll loop (STATUS_REQUEST then
  REPORT_ERRORS each tick, ~1000 ms) satisfies this incidentally; removing or slowing the
  REPORT_ERRORS poll would change firmware pause behaviour, not just this library's error visibility.

## Print Job Flow

A print job uses the same data-file commands as a macro or a firmware image, with these differences
(`PrinterSubsystem#startPrintJob`; legacy `TransferGCodeToPrinterTask`/`HardwarePrinter.sendDataFileChunk`):

1. `SEND_PRINT_FILE_START` (0x97) with the 16-character job id — the "reprintable" start (a macro
   uses `START_OF_DATA_FILE`, 0x90). Everything else about the transfer is identical.
2. The gcode, line by line: drop a `;` comment, strip whitespace, skip an empty line, terminate with
   `\r` (not `\n`; `EXECUTE_GCODE` uses `\n`), and pack the result into **exactly 512-character**
   `DATA_FILE_CHUNK`s (0x91) numbered from 0 (`%08X`). A line may straddle two chunks. No padding.
3. The final, shorter chunk is an `END_OF_DATA_FILE` (0x92) with the same sequence numbering and a
   `%04X` length. If the data ends exactly on a 512 boundary the last full chunk is still the END.
4. `INITIATE_PRINT` (0x94) with the job id. Legacy sent this once the *second* chunk was acked, so the
   printer printed while the rest arrived (and a stalled transfer starved it); rbxslicer sends it only
   after the END is acked.
5. Before step 1 the host overwrites the firmware's own filament scalars with 1.0
   (`SET_E/D_FILAMENT_INFO`, `SET_E/D_FEED_RATE_MULTIPLIER`), because the slice already bakes them in.
   It then sends one `SET_TEMPERATURES` (0xC3) with the sliced materials' library temperatures
   (`MaterialTemperatureLoader`): the job's `M139`/`M103`/`M104 S`/`M140` are bare and heat to the firmware's
   *present* targets, which it loads from the reel EEPROM — so without this an edited library material is
   ignored. Skipped when no material is known. The firmware keeps the targets until the job ends, then
   reloads the reel's own. Nozzle 0 takes extruder D's material on a dual-material head (E otherwise),
   nozzle 1 takes E's. Bed and chamber are shared: of the materials the job prints with, the bed takes the
   higher and the chamber (an inverted fan setpoint) the lower. Legacy's PLA override is not ported — see
   `rbxslicer-printer/CLAUDE.md`, "Print jobs".

Every packet gets an `ACK_WITH_ERRORS`; any error flag aborts the transfer (legacy only ever checked
`SD_CARD` on the start, and its chunk check required every flag at once, so it never fired).
`PAUSE_RESUME_PRINT` (0x98, payload `1` pause / `0` resume) and `ABORT_PRINT` (0xFF) control the job;
progress is `STATUS_RESPONSE`'s `printJobLineNumber` against the job's statistics `numberOfLines`.
Cancelling over USB is: bed and nozzle heaters off (`M140 S0`, `M104 S0`, `M104 T0`), `ABORT_PRINT`,
wait until the printer reports idle, then run the `abort_print` macro as a job.

**Via a Root** the file is not streamed through `writeData` (one HTTP round trip per 512 characters).
As legacy: `POST printerControl/sendStatistics` (the job's `PrintJobStatistics` JSON), SFTP the whole
file to `/home/pi/CEL Root/PrintJobs/<id>/<id>_robox.gcode`, then `POST remoteControl/printJob` with the
bare job id; the Root streams it to its own printer with the sequence above. Cancel is
`POST remoteControl/cancel/` with the body `"true"`/`"false"` **in quotes**. Pause, resume and status
still tunnel through `writeData`.

## Firmware Update Flow

`UPDATE_FIRMWARE` (0x8F) does **not** carry the firmware image inline — its 16-byte payload is
the id of a file already on the SD card:

1. Transfer the firmware image via the normal file-transfer commands
   (`START_OF_DATA_FILE`/`DATA_FILE_CHUNK`/`END_OF_DATA_FILE`).
2. Send `UPDATE_FIRMWARE` (0x8F) with that file's 16-byte id.
3. Firmware validates the file (page-aligned size, within min/max bounds, and a 32-bit checksum
   that must sum to zero across the file — the release build process patches this to zero;
   see `Robox-Firmware/tools/anticheckbin.c`).
4. If valid: replies `ACK_WITH_ERRORS`, waits for the reply to finish transmitting, then reprograms
   flash and resets — no further reply is sent after that.
5. If invalid: replies `ACK_WITH_ERRORS` with `BAD_FIRMWARE_FILE` set; no reset occurs.

---

## Status Enums (single-byte fields in STATUS_RESPONSE)

| Enum | Values |
|---|---|
| `PauseStatus` | 0=NOT_PAUSED, 1=PAUSE_PENDING, 2=PAUSED, 3=RESUME_PENDING, 4=SELFIE_PAUSE |
| `BusyStatus` | 0=NOT_BUSY, 1–5=various filament load/unload ops |
| `EEPROMState` | 0=NOT_PRESENT, 1=NOT_PROGRAMMED, 2=PROGRAMMED |
| `WhyAreWeWaitingState` | 0=NOT_WAITING, 1=COOLING, 2=BED_HEATING, 3=NOZZLE_HEATING |

---

## Key Source Files

```
openautomaker-base/src/main/java/celtech/roboxbase/comms/
├── SerialPortManager.java              transport
├── HardwareCommandInterface.java       read/write loop
├── CommandInterface.java               state machine
├── async/AsyncWriteThread.java         command queue
├── RoboxTxPacket.java                  TX base class
├── RoboxRxPacket.java                  RX base class
├── RoboxRxPacketFactory.java           RX dispatch
├── TxPacketTypeEnum.java               TX cmd definitions
├── RxPacketTypeEnum.java               RX cmd definitions
├── RoboxCommsState.java                connection states
├── remote/FixedDecimalFloatFormat.java float encoding
├── remote/PrinterIDDataStructure.java  printer ID layout
├── rx/StatusResponse.java              status packet
├── rx/HeadEEPROMDataResponse.java
├── rx/ReelEEPROMDataResponse.java
├── rx/PrinterIDResponse.java
├── rx/GCodeDataResponse.java
├── rx/ListFilesResponseImpl.java
├── rx/SendFile.java
├── rx/HoursCounterResponse.java
├── rx/DebugDataResponse.java
├── rx/FirmwareResponse.java
├── rx/AckResponse.java
└── rx/FirmwareError.java               error bitmap enum
```
