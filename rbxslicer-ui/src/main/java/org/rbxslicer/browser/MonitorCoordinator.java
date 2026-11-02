package org.rbxslicer.browser;

import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.OptionalInt;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroId;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.Heater;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges the Monitor idle status page's single-printer live-telemetry watch to the JS layer —
 * split out of {@code PrinterDiscoveryCoordinator} (now {@link PrinterPanelCoordinator}), the
 * same way {@link ProjectCoordinator} was split out for projects (see that class's own Javadoc):
 * neither the printers panel nor its coordinator needs to know the Monitor page exists.
 *
 * <p>There is deliberately no separate "watched printer" identity here — the Monitor page always
 * follows the panel's own active-printer selection (see class Javadoc's own "Active printer"
 * section on {@link PrinterPanelCoordinator}), so a second, independently-settable identity would
 * just be a redundant source of truth that could drift from it. {@link #detailEnabled} tracks
 * only whether the Monitor page is currently open at all.
 *
 * <h3>Dialog-scoped</h3>
 * {@link #startPrinterDetail()}/{@link #stopPrinterDetail()} are dialog-scoped, like
 * {@code PrinterDiscoveryCoordinator#startDiscovery}/{@code #stopDiscovery} — the Monitor page
 * starts on mount and stops on unmount (see
 * {@code BridgeContract#CMD_START_PRINTER_DETAIL}/{@code #CMD_STOP_PRINTER_DETAIL}).
 *
 * <h3>Threading</h3>
 * {@link #pushIfActive} is called from {@link PrinterPanelCoordinator#addPrinterStateListener}
 * synchronously on whatever thread a tracked printer's live state ticked on — not necessarily
 * {@code AppBridge}'s {@code printer-io} thread. {@link #detailEnabled} is {@code volatile} for
 * that reason: read from whichever thread a tick fires on, written from {@code printer-io} by
 * {@link #startPrinterDetail()}/{@link #stopPrinterDetail()}.
 */
@Singleton
public class MonitorCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** How long a light command may take before the page is told it failed. One printer round trip
	 *  is normally a few milliseconds; this only matters when a printer stops answering mid-command. */
	private static final long COMMAND_TIMEOUT_SECONDS = 5;

	private final PrinterPanelCoordinator panelCoordinator;
	private final PrinterSubsystem subsystem;
	private final MaterialLibraryManager materials;
	private final MacroExpander macros;
	private final PrintingPreferences printingPreferences;
	private final CameraFeed cameraFeed;

	private final BiConsumer<RegisteredPrinter, PrinterState> onPrinterStateTick = this::pushIfActive;
	private final Runnable onActivePrinterChanged = this::pushActivePrinterDetail;

	/** Whether the Monitor page is currently open — see class Javadoc's own note on why there is no
	 *  separate watched-printer identity. Volatile — see class Javadoc's "Threading" section. */
	private volatile boolean detailEnabled;

	@Inject
	public MonitorCoordinator(PrinterPanelCoordinator panelCoordinator, PrinterSubsystem subsystem,
			MaterialLibraryManager materials, MacroExpander macros, PrintingPreferences printingPreferences)
	{
		this.materials = materials;
		this.macros = macros;
		this.printingPreferences = printingPreferences;
		this.panelCoordinator = panelCoordinator;
		this.subsystem = subsystem;
		this.cameraFeed = new CameraFeed(panelCoordinator::activePrinter, subsystem, this::push);
	}

	/** Subscribes to every tracked printer's live state tick and to active-printer changes. Call
	 *  once, at app startup. */
	public void start()
	{
		panelCoordinator.addPrinterStateListener(onPrinterStateTick);
		panelCoordinator.addActivePrinterListener(onActivePrinterChanged);
		LOGGER.info("MonitorCoordinator started");
	}

	/** Unsubscribes. Call on window close. */
	public void stop()
	{
		panelCoordinator.removePrinterStateListener(onPrinterStateTick);
		panelCoordinator.removeActivePrinterListener(onActivePrinterChanged);
		detailEnabled = false;
		cameraFeed.shutdown();
		LOGGER.info("MonitorCoordinator stopped");
	}

	/**
	 * Starts pushing the active printer's live {@link PrinterState} detail — see
	 * {@code BridgeContract#CMD_START_PRINTER_DETAIL}. Always follows whichever printer is
	 * currently active in the panel; every tracked printer already carries a {@link PrinterState}
	 * listener via {@link PrinterPanelCoordinator}, so this adds no new listener — it just tells
	 * {@link #pushIfActive} to start pushing.
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 */
	public ObjectNode startPrinterDetail()
	{
		RegisteredPrinter printer = panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		detailEnabled = true;
		return PrinterJson.printerStateJson(printer.getIdentity(), printer.getState(),
				printer.getLights().orElse(null), materials);
	}

	/** Idempotent. See {@code BridgeContract#CMD_STOP_PRINTER_DETAIL}. */
	public void stopPrinterDetail()
	{
		detailEnabled = false;
	}

	/**
	 * Starts the Camera tab's snapshot feed for the active printer — see
	 * {@code BridgeContract#CMD_START_CAMERA_FEED}. Returns at once: the snapshots are taken on the
	 * feed's own thread and arrive as {@code cameraFrame} pushes. Idempotent.
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 */
	public void startCameraFeed()
	{
		panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
		cameraFeed.start();
	}

	/** Idempotent. See {@code BridgeContract#CMD_STOP_CAMERA_FEED}. */
	public void stopCameraFeed()
	{
		cameraFeed.stop();
	}

	/**
	 * The JPEG last taken for {@code identity}'s camera, or {@code null} — what
	 * {@code app://printer-camera/<identity>} serves.
	 */
	byte[] cameraFrame(String identity)
	{
		return cameraFeed.frame(identity);
	}

	/**
	 * Sets the active printer's chamber light — see {@code BridgeContract#CMD_SET_CHAMBER_LIGHT}.
	 * Blocks (on the caller's {@code printer-io} thread) until the printer acknowledged the
	 * command, then pushes the now-recorded light state to the page.
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if the printer isn't connected, rejected the command, or
	 *         didn't answer in time
	 */
	public void setChamberLight(boolean on, boolean daylight) throws Exception
	{
		RegisteredPrinter printer = commandTarget();
		await(subsystem.setChamberLight(printer, on, daylight));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Sets the active printer's head light — see {@code BridgeContract#CMD_SET_HEAD_LIGHT}. Same
	 * contract as {@link #setChamberLight}.
	 */
	public void setHeadLight(boolean on) throws Exception
	{
		RegisteredPrinter printer = commandTarget();
		await(subsystem.setHeadLight(printer, on));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Homes all axes on the active printer by running the {@code home_all} macro
	 * as an SD-card job — see {@code BridgeContract#CMD_HOME_ALL}. Blocks (on the caller's
	 * {@code printer-io} thread) until the printer acknowledged the job start; the homing itself
	 * keeps running afterwards, visible as the printer's running job id (see
	 * {@code PrinterJson#connectedStatusToken}).
	 *
	 * <p>The macro is expanded for the printer's own model and attached head, so a head with its
	 * own variant (e.g. {@code RBXDV-S1}, which has no {@code T0}) gets that variant. A printer
	 * whose model hasn't been read yet, or with no head fitted, expands with the library's
	 * defaults. Flags match the legacy {@code homeAllAxes}: no nozzle requirement; the safety flag is
	 * the {@linkplain PrintingPreferences#isSafetyFeaturesEnabled() safety-features preference}.
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if the printer isn't connected, isn't idle, rejected the job,
	 *         or didn't answer in time
	 */
	public void homeAll() throws Exception
	{
		runHomeMacro(MacroId.HOME_ALL);
	}

	/**
	 * Homes one axis of the active printer by running that axis's macro ({@code home_x},
	 * {@code home_y} or {@code home_z}) as an SD-card job — see {@code BridgeContract#CMD_HOME_AXIS}.
	 * Same contract as {@link #homeAll}. Unlike a bare {@code G28 Z}, {@code home_z} first homes and
	 * centres Y so the bed probe lands on the bed, and the expansion is per printer model and head.
	 *
	 * @param axis {@code "x"}, {@code "y"} or {@code "z"}, case-insensitive
	 * @throws IllegalArgumentException if {@code axis} is none of those
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if the printer isn't connected, isn't idle, rejected the job,
	 *         or didn't answer in time
	 */
	public void homeAxis(String axis) throws Exception
	{
		MacroId macro = switch (axis == null ? "" : axis.toLowerCase(java.util.Locale.ROOT))
		{
			case "x" -> MacroId.HOME_X;
			case "y" -> MacroId.HOME_Y;
			case "z" -> MacroId.HOME_Z;
			default -> throw new IllegalArgumentException("'axis' must be x, y or z: " + axis);
		};
		runHomeMacro(macro);
	}

	/**
	 * Jogs one axis of the active printer by a relative distance — see
	 * {@code BridgeContract#CMD_JOG_AXIS}. Blocks (on the caller's {@code printer-io} thread) until
	 * the printer acknowledged the move and the switch back to absolute mode, then pushes state.
	 *
	 * @param axis     {@code "x"}, {@code "y"} or {@code "z"}, case-insensitive
	 * @param distance signed millimetres
	 * @throws IllegalArgumentException if {@code axis} or {@code distance} is invalid
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if the printer isn't connected, isn't idle, rejected the move,
	 *         or didn't answer in time
	 */
	public void jogAxis(String axis, double distance) throws Exception
	{
		if (axis == null || axis.length() != 1)
			throw new IllegalArgumentException("'axis' must be x, y or z: " + axis);
		RegisteredPrinter printer = commandTarget();
		await(subsystem.jogAxis(printer, axis.charAt(0), distance));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Sets one heater's target on the active printer — see {@code BridgeContract#CMD_SET_HEATER_TARGET}.
	 * Blocks (on the caller's {@code printer-io} thread) until the printer acknowledged the command,
	 * then pushes state.
	 *
	 * @param heater {@code "nozzle0"}, {@code "nozzle1"}, {@code "bed"} or {@code "ambient"}
	 * @throws IllegalArgumentException if {@code heater} or {@code target} is invalid
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if the printer isn't connected, isn't idle, rejected the command,
	 *         or didn't answer in time
	 */
	public void setHeaterTarget(String heater, int target) throws Exception
	{
		Heater which = parseHeater(heater);
		RegisteredPrinter printer = commandTarget();
		await(subsystem.setHeaterTarget(printer, which, target));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Switches a nozzle or the bed of the active printer on or off — see
	 * {@code BridgeContract#CMD_SET_HEATER_ON}. Turning on heats to the heater's last known target
	 * ({@link RegisteredPrinter#getLastHeaterTarget}), else to the loaded reel's material
	 * temperature; with neither it fails rather than switching a heater on at 0°.
	 *
	 * @throws IllegalArgumentException if {@code heater} is invalid or is the chamber
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if there is no target to heat to, or as {@link #setHeaterTarget}
	 */
	public void setHeaterOn(String heater, boolean on) throws Exception
	{
		Heater which = parseHeater(heater);
		if (which == Heater.AMBIENT)
			throw new IllegalArgumentException("The chamber has no on/off: it is automatic");
		RegisteredPrinter printer = commandTarget();
		int onTarget = on ? targetToHeatTo(printer, which) : 0;
		await(subsystem.setHeaterOn(printer, which, on, onTarget));
		pushIfActive(printer, printer.getState());
	}

	private static Heater parseHeater(String heater)
	{
		return switch (heater == null ? "" : heater.toLowerCase(Locale.ROOT))
		{
			case "nozzle0" -> Heater.NOZZLE_0;
			case "nozzle1" -> Heater.NOZZLE_1;
			case "bed" -> Heater.BED;
			case "ambient" -> Heater.AMBIENT;
			default -> throw new IllegalArgumentException("'heater' must be nozzle0, nozzle1, bed or ambient: " + heater);
		};
	}

	/**
	 * What a heater being switched on should heat to: its last known target, else the temperature of
	 * the material in the reel that feeds it. A dual-material head's heater 0 (the {@code S}/left
	 * nozzle) is fed by reel 1 and heater 1 by reel 0 (legacy {@code printProject}'s mapping); a
	 * single-heater head's only nozzle, and the bed, use reel 0.
	 */
	private int targetToHeatTo(RegisteredPrinter printer, Heater heater)
	{
		OptionalInt last = printer.getLastHeaterTarget(heater);
		if (last.isPresent())
			return last.getAsInt();

		PrinterState state = printer.getState();
		int heaterCount = state.getHead().getHead().map(h -> h.getNozzleHeaters().size()).orElse(1);
		ReelState reel = heater == Heater.NOZZLE_0 && heaterCount > 1 ? state.getReel1() : state.getReel0();
		String filamentId = reel.getFilamentId();
		if (materials != null && filamentId != null && !filamentId.isBlank())
		{
			RbxMaterial material = materials.findById(filamentId).orElse(null);
			if (material != null)
			{
				int fromMaterial = heater == Heater.BED ? material.getBedTemperatureC() : material.getNozzleTemperatureC();
				if (fromMaterial > 0)
					return fromMaterial;
			}
		}
		throw new IllegalStateException("No target to heat to — set a target first");
	}

	private void runHomeMacro(MacroId macro) throws Exception
	{
		RegisteredPrinter printer = commandTarget();

		DiscoveredPrinter discovered = printer.getDiscoveredPrinter();
		String model = discovered.getModel();
		String headTypeCode = printer.getState().getHead().getTypeCode();
		List<String> lines = macros.expand(macro.getMacroBaseName(),
				model == null || model.isBlank() ? null : model,
				headTypeCode == null || headTypeCode.isBlank() ? null : headTypeCode,
				false, false, printingPreferences.isSafetyFeaturesEnabled());

		await(subsystem.runMacroJob(printer, macro.getMacroJobId(), lines));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Ejects the filament on one extruder of the active printer ({@code M121 E|D}) — see
	 * {@code BridgeContract#CMD_EJECT_FILAMENT}. Blocks (on the caller's {@code printer-io} thread)
	 * until the printer acknowledged the command; the eject itself keeps running afterwards,
	 * visible as the printer's busy status.
	 *
	 * @param reel 0 for reel 0 (extruder {@code E}), 1 for reel 1 (extruder {@code D})
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalArgumentException if {@code reel} isn't 0 or 1
	 * @throws IllegalStateException if the printer isn't connected, isn't idle, has no filament
	 *         loaded on that extruder, rejected the command, or didn't answer in time
	 */
	public void ejectFilament(int reel) throws Exception
	{
		RegisteredPrinter printer = commandTarget();
		await(subsystem.ejectFilament(printer, reel));
		pushIfActive(printer, printer.getState());
	}

	/**
	 * Ejects the active printer's print head by running the {@code remove_head} macro as an
	 * SD-card job — see {@code BridgeContract#CMD_REMOVE_HEAD}. Same contract as {@link #homeAll}:
	 * blocks until the printer acknowledged the job start, and the removal keeps running
	 * afterwards, visible as the printer's running job id.
	 *
	 * <p>Flags match the legacy {@code removeHead}: nozzle 0 in use, safety features per the
	 * {@linkplain PrintingPreferences#isSafetyFeaturesEnabled() preference} (as for {@link #homeAll}).
	 *
	 * @throws NoSuchElementException if no printer is currently active
	 * @throws IllegalStateException if no head is fitted, or the printer isn't connected, isn't
	 *         idle, rejected the job, or didn't answer in time
	 */
	public void removeHead() throws Exception
	{
		RegisteredPrinter printer = commandTarget();
		HeadState head = printer.getState().getHead();
		if (head.getEepromState() == EEPROMState.NOT_PRESENT)
			throw new IllegalStateException("No print head is fitted: " + printer.getIdentity());

		MacroId macro = MacroId.REMOVE_HEAD;
		String model = printer.getDiscoveredPrinter().getModel();
		String headTypeCode = head.getTypeCode();
		List<String> lines = macros.expand(macro.getMacroBaseName(),
				model == null || model.isBlank() ? null : model,
				headTypeCode == null || headTypeCode.isBlank() ? null : headTypeCode,
				true, false, printingPreferences.isSafetyFeaturesEnabled());

		await(subsystem.runMacroJob(printer, macro.getMacroJobId(), lines));
		pushIfActive(printer, printer.getState());
	}

	private RegisteredPrinter commandTarget()
	{
		return panelCoordinator.activePrinter()
				.orElseThrow(() -> new NoSuchElementException("No printer selected"));
	}

	/**
	 * Waits for a printer command, unwrapping its failure so the bridge's status mapping sees the
	 * real exception (an {@link IllegalStateException} is a 409) rather than an
	 * {@link ExecutionException} wrapper.
	 */
	static void await(java.util.concurrent.CompletableFuture<?> command) throws Exception
	{
		try
		{
			command.get(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		}
		catch (ExecutionException e)
		{
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			if (cause instanceof java.util.concurrent.CompletionException && cause.getCause() != null)
				cause = cause.getCause();
			throw cause instanceof Exception ex ? ex : e;
		}
		catch (TimeoutException e)
		{
			throw new IllegalStateException("The printer didn't answer in time", e);
		}
	}

	/**
	 * Pushes {@code {printerState: {...}}} if {@code p} is the currently-active printer and detail
	 * is enabled; otherwise a no-op. Called from every tracked printer's live state tick (see
	 * {@link PrinterPanelCoordinator#addPrinterStateListener}) — unlike
	 * {@link PrinterPanelCoordinator}'s own coarse push, this pushes on every tick with no dedup,
	 * since a live temperature readout is expected to change every tick and
	 * {@link PrinterJson#printerStateJson} is cheap.
	 */
	private void pushIfActive(RegisteredPrinter p, PrinterState state)
	{
		if (!detailEnabled || !p.getIdentity().equals(panelCoordinator.activePrinterId()))
			return;

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printerState", PrinterJson.printerStateJson(p.getIdentity(), state, p.getLights().orElse(null), materials));
		push(patch.toString());
	}

	/**
	 * Pushes fresh detail for the newly-active printer as soon as the selection changes, rather
	 * than waiting for its next {@link PrinterState} tick (up to ~1s away) — the Monitor page
	 * following a different active printer should show that printer's own temperatures
	 * immediately, not the previous printer's stale readout for a moment.
	 */
	private void pushActivePrinterDetail()
	{
		if (!detailEnabled)
			return;
		panelCoordinator.activePrinter().ifPresent(p -> pushIfActive(p, p.getState()));
	}
}
