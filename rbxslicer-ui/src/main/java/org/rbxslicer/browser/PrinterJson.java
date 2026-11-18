package org.rbxslicer.browser;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.macro.MacroId;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * JSON view mapping for the printers panel and the Add Printer modal.
 *
 * <p>{@link RegisteredPrinter} and {@link RegisteredServer} are not Jackson-serializable — they
 * are live objects holding listener lists and comms channels — so every shape here is a view DTO
 * assembled by hand, not a direct serialization.
 *
 * <p>A network-discovered printer's {@code model}/{@code edition}/{@code serialNumber}/
 * {@code firmwareVersion}/{@code friendlyName} are Root-derived placeholders until the printer is
 * actually connected (see {@code rbxslicer-printer/CLAUDE.md}'s "Network printers' model/edition/
 * serial are unknown at discovery time" note) — {@link #discoveredPrinterSummaryJson} deliberately
 * omits all of them except {@code friendlyName} (the Root's own name, which is at least honest
 * about what it is), rather than render a serial number or firmware version that isn't real.
 */
final class PrinterJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Full reel length assumed when the library has none (0/absent) for a reel's material. */
	static final int DEFAULT_REEL_LENGTH_M = 240;

	private PrinterJson() {}

	// -------------------------------------------------------------------------
	// Registered printers (the panel)
	// -------------------------------------------------------------------------

	static ArrayNode printersArray(List<RegisteredPrinter> printers)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (RegisteredPrinter p : printers)
			array.add(printerSummaryJson(p));
		return array;
	}

	/**
	 * The printer hardware models a virtual printer can be added as — the Add Printer modal's
	 * "Virtual printer" model dropdown. Static for the lifetime of the app (the bundled definition
	 * set never changes at runtime), so this is hydrated once via {@code getAppState}'s {@code
	 * printerModels} field rather than pushed.
	 *
	 * @param models the definition set from {@link PrinterSubsystem#printerModels()}
	 */
	static ArrayNode printerModelsArray(List<RbxPrinter> models)
	{
		ArrayNode array = MAPPER.createArrayNode();
		for (RbxPrinter model : models)
		{
			ObjectNode node = MAPPER.createObjectNode().put("id", model.getId()).put("name", model.getName());
			node.set("compatibleHeads", compatibleHeadsArray(model));
			array.add(node);
		}
		return array;
	}

	/** The print head ids {@code model} accepts, in the definition's own order. */
	private static ArrayNode compatibleHeadsArray(RbxPrinter model)
	{
		ArrayNode heads = MAPPER.createArrayNode();
		model.getCompatibleHeads().forEach(heads::add);
		return heads;
	}

	/**
	 * Flattens one tracked printer into the shape {@code workspace-mode.js} renders as a
	 * {@code <printer-card>}. {@code name} is resolved via {@link #resolveName} — the printer's own
	 * identity, not its hardware model (two printers of the same model must render distinct
	 * cards); {@code model} carries the hardware model name separately, for the card's secondary
	 * text. {@code status} is one of eight tokens (see {@link #statusToken}) — no English string is
	 * minted here (Rule I-2: web-layer strings belong in the web layer's own message catalogue,
	 * not Java) — with {@code detailToken} carrying the sub-state within {@code paused}/{@code
	 * heating}/{@code busy} (see {@link #detailToken}) and {@code jobLine} the current
	 * {@code printJobLineNumber} whenever {@code status} is {@code printing} (there is still no
	 * total line count anywhere in the tree to turn this into a percentage — see
	 * {@code rbxslicer-ui/CLAUDE.md}'s component map row for the printers panel). {@code reels}/
	 * {@code head} carry the same live material/head detail the Monitor page's watch shows (see
	 * {@link #reelStateJson}/{@link #headStateJson}) — unlike the Monitor page's dialog-scoped
	 * watch, this rides along on every push every registered printer already gets, so the panel no
	 * longer has to stay coarser than what {@code PrinterStatePollService} already polls.
	 * {@code removable} is {@code false} only for USB — see {@link PrinterSubsystem#removePrinter}.
	 * {@code connection} is {@code "unstable"} while the owning Root's network is flagged flaky
	 * (see {@link #connectionToken}), {@code "stable"} otherwise.
	 */
	static ObjectNode printerSummaryJson(RegisteredPrinter p)
	{
		return printerSummaryJson(p, null);
	}

	/**
	 * As {@link #printerSummaryJson(RegisteredPrinter)}, resolving each reel's full length against
	 * {@code materials} for its {@code remainingPct} (see {@link #reelStateJson}).
	 */
	static ObjectNode printerSummaryJson(RegisteredPrinter p, MaterialLibraryManager materials)
	{
		DiscoveredPrinter dp = p.getDiscoveredPrinter();
		PrinterState state = p.getState();

		ObjectNode json = MAPPER.createObjectNode()
				.put("identity", p.getIdentity())
				.put("name", resolveName(dp, p.getDefinition(), p.getIdentity()))
				.put("model", p.getDefinition().map(RbxPrinter::getName).orElse(dp.getModel()))
				.put("connectionType", p.getType().name())
				.put("status", statusToken(p.getStatus(), state))
				.put("detailToken", detailToken(p.getStatus(), state))
				.put("jobLine", state.getPrintJobLineNumber())
				.put("meta", metaLine(p.getType(), dp))
				.put("serverAddress", p.getType() == ConnectionType.NETWORK ? dp.getServerAddress() : null)
				.put("colourHex", dp.getColourHex())
				.put("removable", p.getType() != ConnectionType.USB)
				.put("connection", connectionToken(p))
				.put("hasCamera", hasCamera(p));

		json.set("reels", reelsJson(state, materials));
		json.set("head", headStateJson(state.getHead()));
		// Which heads the virtual-printer head picker may offer — empty until a definition resolves.
		json.set("compatibleHeads", p.getDefinition().map(PrinterJson::compatibleHeadsArray)
				.orElseGet(MAPPER::createArrayNode));
		// The head's travel, for the Monitor scene — null until a definition resolves.
		json.set("printVolume", p.getDefinition().<JsonNode>map(PrinterJson::printVolumeJson)
				.orElseGet(MAPPER::nullNode));
		// Where a model may sit: the print volume less the fitted head's Z reduction — null until a definition resolves.
		double[] build = buildVolume(p);
		json.set("buildVolume", build == null ? MAPPER.nullNode()
				: MAPPER.createObjectNode().put("x", build[0]).put("y", build[1]).put("z", build[2]));
		return json;
	}

	/**
	 * The volume models may occupy, {@code {width, depth, height}} in mm: the definition's print
	 * volume with the fitted head's {@code zReductionMm} taken off the height — the same limit
	 * {@code rbxslicer-workflow}'s {@code SliceValidator} enforces. No reduction applies while no head
	 * resolves. {@code null} when no definition resolves or a dimension isn't positive.
	 */
	static double[] buildVolume(RegisteredPrinter p)
	{
		return p.getDefinition()
				.map(d -> new double[] { d.getPrintVolumeWidthMm(), d.getPrintVolumeDepthMm(),
						d.getPrintVolumeHeightMm() - p.getState().getHead().getHead().map(RbxPrintHead::getZReductionMm).orElse(0f) })
				.filter(v -> v[0] > 0 && v[1] > 0 && v[2] > 0)
				.orElse(null);
	}

	/** The definition's print volume as {@code {x, y, z}} in mm. */
	static ObjectNode printVolumeJson(RbxPrinter definition)
	{
		return MAPPER.createObjectNode()
				.put("x", definition.getPrintVolumeWidthMm())
				.put("y", definition.getPrintVolumeDepthMm())
				.put("z", definition.getPrintVolumeHeightMm());
	}

	/**
	 * Both reels, each tagged with its {@code reel} slot and {@code loaded} — whether its extruder
	 * is fitted with the filament switch closed ({@link PrinterState#isFilamentLoaded}), which is
	 * what gates a reel eject. Separate from {@code present} (the reel's EEPROM): a reel can be
	 * inserted with no filament fed.
	 */
	static ArrayNode reelsJson(PrinterState state, MaterialLibraryManager materials)
	{
		ArrayNode reels = MAPPER.createArrayNode();
		reels.add(reelStateJson(state.getReel0(), materials).put("reel", 0).put("loaded", state.isFilamentLoaded(0)));
		reels.add(reelStateJson(state.getReel1(), materials).put("reel", 1).put("loaded", state.isFilamentLoaded(1)));
		return reels;
	}

	/**
	 * {@code "unstable"} when {@code p} is reached through a Root whose
	 * {@code RegisteredServer#isNetworkUnstable()} flag is set, else {@code "stable"}. USB and
	 * virtual printers have no Root, so they are always {@code "stable"}.
	 */
	static String connectionToken(RegisteredPrinter p)
	{
		RegisteredServer via = p.getConnectedVia();
		return connectionToken(via != null && via.isNetworkUnstable());
	}

	/**
	 * Whether {@code p} can be watched through a camera: its owning Root reported one when it
	 * connected (the Root drops them again the moment it leaves {@code CONNECTED}). USB and virtual
	 * printers have no Root, so never. Drives whether the Monitor shows a Camera tab.
	 */
	static boolean hasCamera(RegisteredPrinter p)
	{
		RegisteredServer via = p.getConnectedVia();
		return via != null && !via.getCameras().isEmpty();
	}

	/** The wire token for a Root's {@code networkUnstable} flag. */
	static String connectionToken(boolean networkUnstable)
	{
		return networkUnstable ? "unstable" : "stable";
	}

	/** The name {@link #resolveName} gives {@code printer}, for notifications and the like. */
	static String displayName(RegisteredPrinter printer)
	{
		return resolveName(printer.getDiscoveredPrinter(), printer.getDefinition(), printer.getIdentity());
	}

	/**
	 * The name ladder that gives a printer card its own identity rather than its hardware model's:
	 * the printer's own EEPROM/config friendly name first (populated for all three transports —
	 * see {@link DiscoveredPrinter#getFriendlyName()}), then the resolved hardware definition's
	 * name, then the raw discovered model string, then the identity itself as a last resort.
	 * Package-private for the same testability reason as {@link #statusToken} — see its Javadoc.
	 */
	static String resolveName(DiscoveredPrinter dp, Optional<RbxPrinter> definition, String identity)
	{
		if (dp.getFriendlyName() != null && !dp.getFriendlyName().isBlank())
			return dp.getFriendlyName();
		if (definition.isPresent())
			return definition.get().getName();
		if (dp.getModel() != null && !dp.getModel().isBlank())
			return dp.getModel();
		return identity;
	}

	/**
	 * Package-private (not {@code private}) so {@code PrinterJsonTest} can exercise the
	 * {@link ConnectionStatus}/{@link PrinterState} → status-token mapping directly —
	 * {@link RegisteredPrinter}'s constructors are package-private to
	 * {@code org.rbxslicer.printer.manager}, so a test in this module can't build one to drive
	 * {@link #printerSummaryJson} end-to-end.
	 *
	 * <p>Precedence within {@code CONNECTED} (see {@link #connectedStatusToken}) is deliberate: a
	 * paused job outranks a running one (a printer that is both printing and paused is {@code
	 * paused}, the more actionable fact), a running job outranks a heater wait, and a heater wait
	 * outranks a plain firmware-busy flag — each is the more specific fact where two could apply
	 * at once. {@code CONNECTING} is its own token, not folded into {@code idle}/{@code busy} —
	 * connecting isn't the printer doing work, it's this app still finding out what state it's in.
	 */
	static String statusToken(ConnectionStatus status, PrinterState state)
	{
		return switch (status)
		{
			case DISCONNECTED -> "offline";
			case ERROR -> "error";
			case CONNECTING -> "connecting";
			case CONNECTED -> connectedStatusToken(state);
		};
	}

	private static String connectedStatusToken(PrinterState state)
	{
		// state.isIdle() is the single source of truth for "idle" — see its own Javadoc; the
		// PrinterStatePollService polling cadence reads the same fact via the same method, so this
		// ladder and that one can never drift apart. The paused/printing/heating/busy precedence
		// below is otherwise unchanged.
		if (state.isIdle())
			return "idle";
		if (state.getPauseStatus() != PauseStatus.NOT_PAUSED)
			return "paused";
		// A macro (e.g. homing) runs as an SD-card job, so it reports a running job id like a real
		// print does - but it's the printer doing housekeeping, not a print, so it reads as busy.
		if (runningMacro(state).isPresent())
			return "busy";
		if (state.getRunningPrintJobID() != null && !state.getRunningPrintJobID().isBlank())
			return "printing";
		if (state.getWhyAreWeWaitingState() != WhyAreWeWaitingState.NOT_WAITING)
			return "heating";
		return "busy";
	}

	/**
	 * The sub-state within whichever of {@code paused}/{@code heating}/{@code busy}
	 * {@link #statusToken} resolved to — {@code null} for every other token, including {@code
	 * printing} (its own token already says what matters; {@code jobLine} carries the rest).
	 * Reuses the legacy {@code printerStatus.*} i18n keys {@link PauseStatus}/{@link BusyStatus}
	 * already carry (e.g. {@code "printerStatus.paused"}, {@code "printerStatus.loadingFilamentE"})
	 * rather than minting new ones, and the analogous keys this port adds for
	 * {@link WhyAreWeWaitingState} (see {@link #waitingToken}) — resolving the key to display text
	 * is the web layer's job (Rule I-2), not this one's.
	 */
	static String detailToken(ConnectionStatus status, PrinterState state)
	{
		if (status != ConnectionStatus.CONNECTED)
			return null;
		return switch (connectedStatusToken(state))
		{
			case "paused" -> state.getPauseStatus().getI18nString();
			case "heating" -> waitingToken(state.getWhyAreWeWaitingState());
			case "busy" -> runningMacro(state).map(PrinterJson::macroToken)
					.orElseGet(() -> busyToken(state));
			default -> null;
		};
	}

	/** The firmware's own busy sub-state, else "moving" for a just-acked jog still settling, else none. */
	private static String busyToken(PrinterState state)
	{
		String firmware = state.getBusyStatus().getI18nString();
		if (firmware != null)
			return firmware;
		return state.isCommandPending() ? "printerStatus.moving" : null;
	}

	private static Optional<MacroId> runningMacro(PrinterState state)
	{
		return MacroId.forPrintJobId(state.getRunningPrintJobID());
	}

	/**
	 * The legacy {@code printerStatus.macro.*} key for a running macro job, or {@code null} for one
	 * with no dedicated label (the page then shows plain "busy"). Lives here rather than on
	 * {@link MacroId} because that library deliberately carries no UI strings or keys.
	 */
	private static String macroToken(MacroId macro)
	{
		return switch (macro)
		{
			case HOME_ALL, HOME_ALL_AXIS_IN_SEQUENCE, HOME_X, HOME_Y, HOME_Z -> "printerStatus.macro.homing";
			case REMOVE_HEAD -> "printerStatus.macro.removeHead";
			default -> null;
		};
	}

	private static String waitingToken(WhyAreWeWaitingState waiting)
	{
		return switch (waiting)
		{
			case COOLING -> "printerStatus.cooling";
			case BED_HEATING -> "printerStatus.bedHeating";
			case NOZZLE_HEATING -> "printerStatus.nozzleHeating";
			case NOT_WAITING -> null;
		};
	}

	/**
	 * Package-private, and takes {@link ConnectionType}/{@link DiscoveredPrinter} rather than a
	 * {@link RegisteredPrinter} for the same reason as {@link #statusToken} — see its Javadoc.
	 */
	static String metaLine(ConnectionType type, DiscoveredPrinter dp)
	{
		return switch (type)
		{
			case USB -> "USB · " + orDash(dp.getPortPath());
			case NETWORK -> "Network · " + orDash(dp.getServerAddress());
			case VIRTUAL -> "Virtual";
		};
	}

	private static String orDash(String value)
	{
		return value == null || value.isBlank() ? "—" : value;
	}

	// -------------------------------------------------------------------------
	// Printer state (Monitor idle status page — CMD_START_PRINTER_DETAIL)
	// -------------------------------------------------------------------------

	/**
	 * Flattens one printer's live {@link PrinterState} into the shape {@code monitor-idle-mode.js}
	 * renders as the right-hand status panel — nozzle/bed/chamber temperatures, attached head,
	 * loaded reels, door. Takes {@code identity}/{@code state} rather than a
	 * {@link RegisteredPrinter} for the same testability reason as {@link #statusToken} (see its
	 * Javadoc): package-private so {@code PrinterJsonTest} can exercise it directly.
	 *
	 * <p>Distinct from {@link #printerSummaryJson}'s own {@code reels}/{@code head} fields — those
	 * ride along on every registered-printer push and cover only material/head identity, while
	 * this one is requested per-printer, dialog-scoped to whichever single printer a Monitor page
	 * has open, and additionally carries temperatures and the chamber door — see its own Javadoc.
	 */
	static ObjectNode printerStateJson(String identity, PrinterState state)
	{
		return printerStateJson(identity, state, null);
	}

	/**
	 * As {@link #printerStateJson(String, PrinterState)}, plus a {@code lights} field: what the
	 * host last commanded the chamber/head lights to (see {@link LightState}), or JSON
	 * {@code null} if no light command has been sent since the printer connected. That
	 * {@code null} means <em>unknown</em>, not off — the printer never reports light state back.
	 *
	 * @param lights the recorded light state, or {@code null} if none
	 */
	static ObjectNode printerStateJson(String identity, PrinterState state, LightState lights)
	{
		return printerStateJson(identity, state, lights, null);
	}

	/**
	 * As {@link #printerStateJson(String, PrinterState, LightState)}, resolving each reel's full
	 * length against {@code materials} for its {@code remainingPct} (see {@link #reelStateJson}).
	 */
	static ObjectNode printerStateJson(String identity, PrinterState state, LightState lights,
			MaterialLibraryManager materials)
	{
		ObjectNode json = MAPPER.createObjectNode();
		json.put("identity", identity);
		json.set("nozzle0", heaterStateJson(state.getNozzle0()));
		json.set("nozzle1", heaterStateJson(state.getNozzle1()));
		json.set("bed", heaterStateJson(state.getBed()));
		json.set("ambient", MAPPER.createObjectNode()
				.put("current", state.getAmbientTemperature())
				.put("target", state.getAmbientTargetTemperature())
				.put("fanOn", state.isAmbientFanOn()));
		json.set("head", headStateJson(state.getHead()));
		json.set("reel0", reelStateJson(state.getReel0(), materials));
		json.set("reel1", reelStateJson(state.getReel1(), materials));
		json.put("doorOpen", state.isDoorOpen());
		json.set("position", MAPPER.createObjectNode()
				.put("x", state.getHeadPosition().x())
				.put("y", state.getHeadPosition().y())
				.put("z", state.getHeadPosition().z()));
		if (lights == null)
			json.putNull("lights");
		else
			json.set("lights", MAPPER.createObjectNode()
					.put("chamber", lights.chamber())
					.put("daylight", lights.daylight())
					.put("head", lights.head()));
		return json;
	}

	/** Package-private for the same reason as {@link #printerStateJson}. */
	static ObjectNode heaterStateJson(HeaterState heater)
	{
		return MAPPER.createObjectNode()
				.put("current", heater.getCurrentTemperature())
				.put("target", heater.getTargetTemperature())
				.put("firstLayerTarget", heater.getFirstLayerTargetTemperature())
				.put("mode", heater.getMode().name());
	}

	/**
	 * {@code present} is {@code true} whenever a head's EEPROM is physically there, programmed or
	 * not — {@code typeCode}/{@code name} are only meaningful once it's actually
	 * {@link EEPROMState#PROGRAMMED}. {@code name} is the resolved {@code RbxPrintHead}'s
	 * human-friendly name (e.g. {@code "Single Material 0.3mm 0.8mm"}), {@code null} if the type
	 * code doesn't resolve against the print head library. {@code maxTemperatures} is each nozzle
	 * heater's maximum target in °C, in heater order ({@code nozzle0} first) — the limit the host
	 * enforces on a nozzle target — likewise {@code null} if it doesn't resolve. {@code heaterCount} is
	 * that head's nozzle-heater count (1 or 2 — a single-heater head leaves the second reel unused),
	 * likewise {@code null} if the type code doesn't resolve. Package-private for the same reason as
	 * {@link #printerStateJson}.
	 */
	static ObjectNode headStateJson(HeadState head)
	{
		ObjectNode json = MAPPER.createObjectNode()
				.put("present", head.getEepromState() != EEPROMState.NOT_PRESENT)
				.put("typeCode", head.getTypeCode())
				.put("name", head.getHead().map(RbxPrintHead::getName).orElse(null))
				.put("heaterCount", head.getHead().map(h -> h.getNozzleHeaters().size()).orElse(null))
				.put("nozzleCount", head.getHead().map(h -> h.getNozzles().size()).orElse(null))
				.put("compatible", head.isCompatible());
		json.set("maxTemperatures", head.getHead().<JsonNode>map(PrinterJson::maxTemperaturesJson)
				.orElse(MAPPER.nullNode()));
		return json;
	}

	/** One entry per nozzle heater, in the head's heater order (index 0 is {@code nozzle0}). */
	private static ArrayNode maxTemperaturesJson(RbxPrintHead head)
	{
		ArrayNode maxima = MAPPER.createArrayNode();
		head.getNozzleHeaters().forEach(heater -> maxima.add(heater.getMaximumTemperatureC()));
		return maxima;
	}

	/**
	 * {@code present} is {@code true} whenever a reel's EEPROM is physically there — see
	 * {@link #headStateJson}'s same note. {@code materialName} is {@link MaterialType}'s own
	 * human-friendly name (e.g. {@code "PLA"}); {@code name} is the reel's own product/colour name
	 * from its EEPROM (e.g. {@code "Atomic Grey"}). {@code remainingPct} is the EEPROM's remaining
	 * length over the reel's full length — the library material's {@code defaultLengthM}, or
	 * {@link #DEFAULT_REEL_LENGTH_M} if {@code materials} is {@code null}, doesn't know the id, or
	 * records 0 — clamped to 0..100, and JSON {@code null} when no reel is present.
	 * Called from both {@link #printerSummaryJson} (which additionally stamps a {@code reel} index
	 * onto the returned node) and {@link #printerStateJson}.
	 */
	static ObjectNode reelStateJson(ReelState reel, MaterialLibraryManager materials)
	{
		boolean present = reel.getEepromState() != EEPROMState.NOT_PRESENT;
		ObjectNode json = MAPPER.createObjectNode()
				.put("present", present)
				.put("name", reel.getFriendlyName())
				.put("materialId", reel.getFilamentId())
				.put("materialName", reel.getMaterialType() != null ? reel.getMaterialType().getFriendlyName() : null)
				.put("colourHex", reel.getColourHex());
		if (present)
			json.put("remainingPct", remainingPct(reel, materials));
		else
			json.putNull("remainingPct");
		return json;
	}

	static ObjectNode reelStateJson(ReelState reel)
	{
		return reelStateJson(reel, null);
	}

	private static double remainingPct(ReelState reel, MaterialLibraryManager materials)
	{
		int lengthM = materials == null ? 0
				: materials.findById(reel.getFilamentId()).map(RbxMaterial::getDefaultLengthM).orElse(0);
		if (lengthM <= 0)
			lengthM = DEFAULT_REEL_LENGTH_M;
		double pct = reel.getRemainingFilamentMm() / (lengthM * 1000.0) * 100.0;
		return Math.max(0, Math.min(100, pct));
	}

	// -------------------------------------------------------------------------
	// Discovery (the Add Printer modal)
	// -------------------------------------------------------------------------

	/**
	 * The full discovery snapshot — Root servers found so far, printers found on Roots the user has
	 * already paired, and whether a scan is currently running. One shape for every discovery
	 * command response (see {@code BridgeContract}'s discovery commands).
	 *
	 * @param roots discovered Roots, each stamped with whether it's already paired
	 * @param registeredRoots the currently tracked Roots, to resolve each discovered Root's paired flag
	 * @param discoveredPrinters printers found on paired Roots
	 * @param registeredPrinters the currently tracked printers, to resolve each discovered printer's added flag
	 * @param scanning whether discovery is currently running
	 */
	static ObjectNode discoveryStateJson(List<DiscoveredServer> roots, List<RegisteredServer> registeredRoots,
			List<DiscoveredPrinter> discoveredPrinters, List<RegisteredPrinter> registeredPrinters,
			boolean scanning)
	{
		ObjectNode state = MAPPER.createObjectNode();
		state.put("scanning", scanning);

		ArrayNode rootsArray = MAPPER.createArrayNode();
		for (DiscoveredServer root : roots)
			rootsArray.add(rootSummaryJson(root, isPaired(root, registeredRoots)));
		state.set("roots", rootsArray);

		ArrayNode printersArray = MAPPER.createArrayNode();
		for (DiscoveredPrinter dp : discoveredPrinters)
			printersArray.add(discoveredPrinterSummaryJson(dp, isAdded(dp, registeredPrinters)));
		state.set("discoveredPrinters", printersArray);

		return state;
	}

	private static boolean isPaired(DiscoveredServer root, List<RegisteredServer> registeredRoots)
	{
		for (RegisteredServer r : registeredRoots)
		{
			if (r.getDiscoveredRoot().getServerAddress().equals(root.getServerAddress()))
				return true;
		}
		return false;
	}

	/**
	 * A discovered printer is "added" once a tracked printer matches it by {@code printerID} —
	 * the Root {@code listPrinters} connection handle, which network discovery also uses as its
	 * discovery-time placeholder identity (see class Javadoc). Matching on the pair
	 * {@code (printerID, serverAddress)} rather than {@link RegisteredPrinter#getIdentity()} directly
	 * is deliberate: {@code PrinterManager} re-keys a network printer's identity to its real device
	 * serial once connected ({@code reidentify}), but preserves its discovery-time {@code printerID}
	 * across that re-key — so this is the one field a live discovery snapshot and an already-
	 * registered entry are still guaranteed to agree on, mirroring
	 * {@code PrinterManager#isRegistered}/{@code #findNetworkPrinter} in {@code rbxslicer-printer}.
	 */
	private static boolean isAdded(DiscoveredPrinter dp, List<RegisteredPrinter> registeredPrinters)
	{
		String printerID = dp.getPrinterID();
		if (printerID == null || printerID.isBlank())
			return false;

		for (RegisteredPrinter p : registeredPrinters)
		{
			if (p.getType() != ConnectionType.NETWORK)
				continue;
			DiscoveredPrinter registeredDp = p.getDiscoveredPrinter();
			if (printerID.equals(registeredDp.getPrinterID())
					&& java.util.Objects.equals(dp.getServerAddress(), registeredDp.getServerAddress()))
				return true;
		}
		return false;
	}

	/** Package-private so {@code PrinterJsonTest} can exercise it without a {@link RegisteredServer}
	 *  (package-private constructors — see {@link #statusToken}'s Javadoc for the same reasoning). */
	static ObjectNode rootSummaryJson(DiscoveredServer root, boolean paired)
	{
		return MAPPER.createObjectNode()
				.put("serverAddress", root.getServerAddress())
				.put("name", root.getName())
				.put("serverVersion", root.getServerVersion())
				.put("printerCount", root.getPrinterCount())
				.put("upgradeStatus", root.getUpgradeStatus())
				.put("paired", paired);
	}

	/**
	 * Deliberately omits {@code model}/{@code edition}/{@code serialNumber}/{@code firmwareVersion}
	 * — see class Javadoc. {@code friendlyName} is the Root's own name at this stage, not the
	 * printer's, which is why the UI's row meta reads "on &lt;Root name&gt;" rather than a fake
	 * machine-identity line.
	 */
	/** Package-private so {@code PrinterJsonTest} can exercise it directly — see {@link #statusToken}'s Javadoc. */
	static ObjectNode discoveredPrinterSummaryJson(DiscoveredPrinter dp, boolean added)
	{
		return MAPPER.createObjectNode()
				.put("printerID", dp.getPrinterID())
				.put("serverAddress", dp.getServerAddress())
				.put("friendlyName", dp.getFriendlyName())
				.put("colourHex", dp.getColourHex())
				.put("added", added);
	}
}
