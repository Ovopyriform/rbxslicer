package org.rbxslicer.printer.state;

import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable snapshot of a printer's polled runtime state — temperatures, attached head, loaded
 * materials, extruder presence, and job status. Refreshed by {@code PrinterStatePoll} and held on
 * {@code RegisteredPrinter}; one snapshot is swapped in atomically per update.
 *
 * <p>Every field except {@link #getHead()} / {@link #getReel0()} / {@link #getReel1()} is sourced
 * directly from a {@code StatusResponse} poll each tick — see {@link #fromStatusResponse}. Head and
 * reel identity are read less often (only on a presence transition, via head/reel EEPROM reads) and
 * otherwise carried forward from the previous snapshot — see {@link #withHead}, {@link #withReel0},
 * {@link #withReel1}.
 */
public final class PrinterState
{
	/** Placeholder held before the first successful poll. */
	public static final PrinterState UNKNOWN = new PrinterState(
			HeaterState.OFF, HeaterState.OFF, HeaterState.OFF,
			0, 0, false,
			HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1),
			false, false, 0,
			BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, WhyAreWeWaitingState.NOT_WAITING,
			"", 0,
			false, false, false,
			false, false);

	private final HeaterState nozzle0;
	private final HeaterState nozzle1;
	private final HeaterState bed;
	private final int ambientTemperature;
	private final int ambientTargetTemperature;
	private final boolean ambientFanOn;
	private final HeadState head;
	private final ReelState reel0;
	private final ReelState reel1;
	private final boolean extruderEPresent;
	private final boolean extruderDPresent;
	private final int nozzleInUse;
	private final BusyStatus busyStatus;
	private final PauseStatus pauseStatus;
	private final WhyAreWeWaitingState whyAreWeWaitingState;
	private final String runningPrintJobID;
	private final int printJobLineNumber;
	private final boolean doorOpen;
	private final boolean sdCardPresent;
	private final boolean headPowerOn;
	private final boolean filament1Loaded;
	private final boolean filament2Loaded;
	private final HeadPosition headPosition;
	private final boolean commandPending;

	/** As the full constructor, with the head position unknown ({@link HeadPosition#ORIGIN}). */
	public PrinterState(
			HeaterState nozzle0, HeaterState nozzle1, HeaterState bed,
			int ambientTemperature, int ambientTargetTemperature, boolean ambientFanOn,
			HeadState head, ReelState reel0, ReelState reel1,
			boolean extruderEPresent, boolean extruderDPresent, int nozzleInUse,
			BusyStatus busyStatus, PauseStatus pauseStatus, WhyAreWeWaitingState whyAreWeWaitingState,
			String runningPrintJobID, int printJobLineNumber,
			boolean doorOpen, boolean sdCardPresent, boolean headPowerOn,
			boolean filament1Loaded, boolean filament2Loaded)
	{
		this(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature, ambientFanOn,
				head, reel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, HeadPosition.ORIGIN);
	}

	/** As the full constructor, with no command pending. */
	public PrinterState(
			HeaterState nozzle0, HeaterState nozzle1, HeaterState bed,
			int ambientTemperature, int ambientTargetTemperature, boolean ambientFanOn,
			HeadState head, ReelState reel0, ReelState reel1,
			boolean extruderEPresent, boolean extruderDPresent, int nozzleInUse,
			BusyStatus busyStatus, PauseStatus pauseStatus, WhyAreWeWaitingState whyAreWeWaitingState,
			String runningPrintJobID, int printJobLineNumber,
			boolean doorOpen, boolean sdCardPresent, boolean headPowerOn,
			boolean filament1Loaded, boolean filament2Loaded, HeadPosition headPosition)
	{
		this(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature, ambientFanOn,
				head, reel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, headPosition, false);
	}

	@JsonCreator
	public PrinterState(
			@JsonProperty("nozzle0") HeaterState nozzle0,
			@JsonProperty("nozzle1") HeaterState nozzle1,
			@JsonProperty("bed") HeaterState bed,
			@JsonProperty("ambientTemperature") int ambientTemperature,
			@JsonProperty("ambientTargetTemperature") int ambientTargetTemperature,
			@JsonProperty("ambientFanOn") boolean ambientFanOn,
			@JsonProperty("head") HeadState head,
			@JsonProperty("reel0") ReelState reel0,
			@JsonProperty("reel1") ReelState reel1,
			@JsonProperty("extruderEPresent") boolean extruderEPresent,
			@JsonProperty("extruderDPresent") boolean extruderDPresent,
			@JsonProperty("nozzleInUse") int nozzleInUse,
			@JsonProperty("busyStatus") BusyStatus busyStatus,
			@JsonProperty("pauseStatus") PauseStatus pauseStatus,
			@JsonProperty("whyAreWeWaitingState") WhyAreWeWaitingState whyAreWeWaitingState,
			@JsonProperty("runningPrintJobID") String runningPrintJobID,
			@JsonProperty("printJobLineNumber") int printJobLineNumber,
			@JsonProperty("doorOpen") boolean doorOpen,
			@JsonProperty("sdCardPresent") boolean sdCardPresent,
			@JsonProperty("headPowerOn") boolean headPowerOn,
			@JsonProperty("filament1Loaded") boolean filament1Loaded,
			@JsonProperty("filament2Loaded") boolean filament2Loaded,
			@JsonProperty("headPosition") HeadPosition headPosition,
			@JsonProperty("commandPending") boolean commandPending)
	{
		this.nozzle0 = nozzle0;
		this.nozzle1 = nozzle1;
		this.bed = bed;
		this.ambientTemperature = ambientTemperature;
		this.ambientTargetTemperature = ambientTargetTemperature;
		this.ambientFanOn = ambientFanOn;
		this.head = head;
		this.reel0 = reel0;
		this.reel1 = reel1;
		this.extruderEPresent = extruderEPresent;
		this.extruderDPresent = extruderDPresent;
		this.nozzleInUse = nozzleInUse;
		this.busyStatus = busyStatus;
		this.pauseStatus = pauseStatus;
		this.whyAreWeWaitingState = whyAreWeWaitingState;
		this.runningPrintJobID = runningPrintJobID;
		this.printJobLineNumber = printJobLineNumber;
		this.doorOpen = doorOpen;
		this.sdCardPresent = sdCardPresent;
		this.headPowerOn = headPowerOn;
		this.filament1Loaded = filament1Loaded;
		this.filament2Loaded = filament2Loaded;
		this.headPosition = headPosition != null ? headPosition : HeadPosition.ORIGIN;
		this.commandPending = commandPending;
	}

	/**
	 * Builds a snapshot from a freshly-received {@code StatusResponse}, keeping the given head/reel
	 * identity (either carried forward from the previous snapshot, or freshly read this tick).
	 *
	 * @param status the just-received status poll response
	 * @param head   head identity to use for this snapshot
	 * @param reel0  reel 0 identity to use for this snapshot
	 * @param reel1  reel 1 identity to use for this snapshot
	 * @return a new snapshot combining {@code status}'s scalar fields with the given head/reel state
	 */
	public static PrinterState fromStatusResponse(StatusResponse status, HeadState head, ReelState reel0,
			ReelState reel1)
	{
		return new PrinterState(
				new HeaterState(status.getNozzle0HeaterMode(), status.getNozzle0Temperature(),
						status.getNozzle0TargetTemperature(), status.getNozzle0FirstLayerTargetTemperature()),
				new HeaterState(status.getNozzle1HeaterMode(), status.getNozzle1Temperature(),
						status.getNozzle1TargetTemperature(), status.getNozzle1FirstLayerTargetTemperature()),
				new HeaterState(status.getBedHeaterMode(), status.getBedTemperature(),
						status.getBedTargetTemperature(), status.getBedFirstLayerTargetTemperature()),
				status.getAmbientTemperature(), status.getAmbientTargetTemperature(), status.isAmbientFanOn(),
				head, reel0, reel1,
				status.isExtruderEPresent(), status.isExtruderDPresent(), status.getNozzleInUse(),
				status.getBusyStatus(), status.getPauseStatus(), status.getWhyAreWeWaitingState(),
				status.getRunningPrintJobID(), status.getPrintJobLineNumber(),
				status.isDoorOpen(), status.issdCardPresent(), status.isHeadPowerOn(),
				status.isFilament1SwitchStatus(), status.isFilament2SwitchStatus(),
				new HeadPosition(status.getHeadXPosition(), status.getHeadYPosition(), status.getHeadZPosition()));
	}

	/**
	 * Whether the printer is doing nothing a human would call "busy" — not paused, no running
	 * print job, not waiting on a heater, no firmware-busy flag set, and no host command still
	 * settling ({@link #isCommandPending()}). Single source of truth
	 * for "idle" across this module and {@code rbxslicer-ui}'s own status ladder (see
	 * {@code PrinterJson#connectedStatusToken}) — both must read this rather than re-deriving it.
	 */
	public boolean isIdle()
	{
		return pauseStatus == PauseStatus.NOT_PAUSED
				&& (runningPrintJobID == null || runningPrintJobID.isBlank())
				&& whyAreWeWaitingState == WhyAreWeWaitingState.NOT_WAITING
				&& busyStatus == BusyStatus.NOT_BUSY
				&& !commandPending;
	}

	public HeaterState getNozzle0() { return nozzle0; }
	public HeaterState getNozzle1() { return nozzle1; }
	public HeaterState getBed() { return bed; }
	public int getAmbientTemperature() { return ambientTemperature; }
	public int getAmbientTargetTemperature() { return ambientTargetTemperature; }
	public boolean isAmbientFanOn() { return ambientFanOn; }
	public HeadState getHead() { return head; }
	public ReelState getReel0() { return reel0; }
	public ReelState getReel1() { return reel1; }
	public boolean isExtruderEPresent() { return extruderEPresent; }
	public boolean isExtruderDPresent() { return extruderDPresent; }
	public int getNozzleInUse() { return nozzleInUse; }
	public BusyStatus getBusyStatus() { return busyStatus; }
	public PauseStatus getPauseStatus() { return pauseStatus; }
	public WhyAreWeWaitingState getWhyAreWeWaitingState() { return whyAreWeWaitingState; }
	public String getRunningPrintJobID() { return runningPrintJobID; }
	public int getPrintJobLineNumber() { return printJobLineNumber; }
	public boolean isDoorOpen() { return doorOpen; }
	public boolean isSdCardPresent() { return sdCardPresent; }
	public boolean isHeadPowerOn() { return headPowerOn; }
	public boolean isFilament1Loaded() { return filament1Loaded; }
	public boolean isFilament2Loaded() { return filament2Loaded; }
	public HeadPosition getHeadPosition() { return headPosition; }

	/**
	 * Whether a host command (a jog or macro job) was acked and the printer has not yet been seen to
	 * complete its busy → idle cycle — see {@code RegisteredPrinter#beginCommand}. Host bookkeeping,
	 * not a reading: never set by {@link #fromStatusResponse}.
	 */
	public boolean isCommandPending() { return commandPending; }

	/**
	 * Whether {@code extruder} (0 = {@code E}, 1 = {@code D}) can eject filament: the extruder is
	 * fitted <em>and</em> its filament switch is closed. Mirrors legacy {@code HardwarePrinter}'s
	 * {@code canEject} (fitted &amp;&amp; filamentLoaded); the idle half of that rule is {@link #isIdle()}.
	 *
	 * @param extruder 0 for the {@code E} extruder (filament switch 1), 1 for {@code D} (switch 2)
	 * @return false for any other index
	 */
	public boolean isFilamentLoaded(int extruder)
	{
		return switch (extruder)
		{
			case 0 -> extruderEPresent && filament1Loaded;
			case 1 -> extruderDPresent && filament2Loaded;
			default -> false;
		};
	}

	public PrinterState withHead(HeadState newHead)
	{
		return new PrinterState(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature,
				ambientFanOn, newHead, reel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, headPosition, commandPending);
	}

	public PrinterState withReel0(ReelState newReel0)
	{
		return new PrinterState(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature,
				ambientFanOn, head, newReel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, headPosition, commandPending);
	}

	public PrinterState withReel1(ReelState newReel1)
	{
		return new PrinterState(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature,
				ambientFanOn, head, reel0, newReel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, headPosition, commandPending);
	}

	public PrinterState withNozzle0(HeaterState newNozzle0)
	{
		return copy(newNozzle0, nozzle1, bed, ambientTargetTemperature, headPosition, runningPrintJobID);
	}

	public PrinterState withNozzle1(HeaterState newNozzle1)
	{
		return copy(nozzle0, newNozzle1, bed, ambientTargetTemperature, headPosition, runningPrintJobID);
	}

	public PrinterState withBed(HeaterState newBed)
	{
		return copy(nozzle0, nozzle1, newBed, ambientTargetTemperature, headPosition, runningPrintJobID);
	}

	public PrinterState withAmbientTargetTemperature(int newTarget)
	{
		return copy(nozzle0, nozzle1, bed, newTarget, headPosition, runningPrintJobID);
	}

	public PrinterState withHeadPosition(HeadPosition newPosition)
	{
		return copy(nozzle0, nozzle1, bed, ambientTargetTemperature, newPosition, runningPrintJobID);
	}

	public PrinterState withRunningPrintJobID(String newJobId)
	{
		return copy(nozzle0, nozzle1, bed, ambientTargetTemperature, headPosition, newJobId);
	}

	public PrinterState withCommandPending(boolean pending)
	{
		if (pending == commandPending)
			return this;
		return new PrinterState(nozzle0, nozzle1, bed, ambientTemperature, ambientTargetTemperature,
				ambientFanOn, head, reel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, headPosition, pending);
	}

	private PrinterState copy(HeaterState n0, HeaterState n1, HeaterState newBed, int ambientTarget,
			HeadPosition position, String jobId)
	{
		return new PrinterState(n0, n1, newBed, ambientTemperature, ambientTarget, ambientFanOn,
				head, reel0, reel1, extruderEPresent, extruderDPresent, nozzleInUse,
				busyStatus, pauseStatus, whyAreWeWaitingState, jobId, printJobLineNumber,
				doorOpen, sdCardPresent, headPowerOn, filament1Loaded, filament2Loaded, position, commandPending);
	}

	@Override
	public String toString()
	{
		return "PrinterState{"
				+ "nozzle0=" + nozzle0 + ", nozzle1=" + nozzle1 + ", bed=" + bed
				+ ", ambient=" + ambientTemperature + "/" + ambientTargetTemperature
				+ ", head=" + head + ", reel0=" + reel0 + ", reel1=" + reel1
				+ ", extruderE/D=" + extruderEPresent + "/" + extruderDPresent
				+ ", busyStatus=" + busyStatus + ", pauseStatus=" + pauseStatus
				+ '}';
	}
}
