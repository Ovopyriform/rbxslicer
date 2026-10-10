package org.rbxslicer.printer.virtual;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.manager.PrinterStateSnapshot;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.protocol.packet.rx.HeadEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM0DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROM1DataResponse;
import org.rbxslicer.printer.protocol.packet.rx.ReelEEPROMDataResponse;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;
import org.rbxslicer.printer.state.HeadPosition;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * Held state of a {@link VirtualPrinterConnection}, seeded from a {@link VirtualPrinterConfig}.
 *
 * <p>Builds the RX response for each read/query command from the current state. No behaviour is
 * simulated yet (temperatures are static ambient, job status is always idle) — this class is the
 * intended extension point for that: a later change would replace the constant fields below
 * (heater modes, job progress, etc.) with values that evolve over time.
 */
final class VirtualPrinterState
{
	private static final int AMBIENT_TEMPERATURE_C = 20;
	private static final float DEFAULT_REMAINING_FILAMENT_MM = 200_000f;

	private volatile VirtualPrinterConfig config;
	private final VirtualMotion motion;

	/** @param definition the model's hardware definition, whose print volume bounds the head; may be {@code null} */
	VirtualPrinterState(VirtualPrinterConfig config, RbxPrinter definition)
	{
		this.config = config;
		this.motion = definition == null ? new VirtualMotion()
				: new VirtualMotion(definition.getPrintVolumeWidthMm(), definition.getPrintVolumeDepthMm(),
						definition.getPrintVolumeHeightMm());
	}

	/** Builds a {@code STATUS_RESPONSE} reflecting current head/reel presence. */
	StatusResponse status()
	{
		StatusResponse status = new StatusResponse();

		status.setNozzle0HeaterMode(HeaterMode.OFF);
		status.setNozzle1HeaterMode(HeaterMode.OFF);
		status.setBedHeaterMode(HeaterMode.OFF);
		status.setAmbientTemperature(AMBIENT_TEMPERATURE_C);
		status.setAmbientTargetTemperature(AMBIENT_TEMPERATURE_C);

		boolean headPresent = config.getHead() != null;
		status.setHeadEEPROMState(headPresent ? EEPROMState.PROGRAMMED : EEPROMState.NOT_PRESENT);
		status.setHeadPowerOn(headPresent);

		status.setReel0EEPROMState(config.getReel0() != null ? EEPROMState.PROGRAMMED : EEPROMState.NOT_PRESENT);
		status.setReel1EEPROMState(config.getReel1() != null ? EEPROMState.PROGRAMMED : EEPROMState.NOT_PRESENT);
		status.setExtruderEPresent(config.getReel0() != null);
		status.setExtruderDPresent(config.getReel1() != null);
		// a virtual reel is always fed: its filament switch is closed whenever the reel is there
		status.setFilament1SwitchStatus(config.getReel0() != null);
		status.setFilament2SwitchStatus(config.getReel1() != null);

		status.setsdCardPresent(true);
		status.setBusyStatus(BusyStatus.NOT_BUSY);
		status.setPauseStatus(PauseStatus.NOT_PAUSED);
		status.setWhyAreWeWaitingState(WhyAreWeWaitingState.NOT_WAITING);
		status.setRunningPrintJobID("");
		status.setPrintJobLineNumber(0);

		HeadPosition position = motion.position();
		status.setHeadXPosition(position.x());
		status.setHeadYPosition(position.y());
		status.setHeadZPosition(position.z());

		return status;
	}

	/**
	 * Builds the {@code REEL_n_EEPROM_DATA} response for the given reel.
	 *
	 * @param reelNumber 0 or 1
	 * @throws IllegalStateException if that reel has no material configured (callers must check
	 *                                {@link StatusResponse#getReelEEPROMState} first, as the real
	 *                                protocol does)
	 */
	ReelEEPROMDataResponse reel(int reelNumber)
	{
		RbxMaterial material = reelNumber == 0 ? config.getReel0() : config.getReel1();
		if (material == null)
			throw new IllegalStateException("Reel " + reelNumber + " has no material loaded");

		ReelEEPROMDataResponse reel = reelNumber == 0 ? new ReelEEPROM0DataResponse() : new ReelEEPROM1DataResponse();
		MaterialType materialType = material.getMaterial();

		reel.updateContents(
				material.getId(),
				material.getFirstLayerNozzleTemperatureC(),
				material.getNozzleTemperatureC(),
				material.getFirstLayerBedTemperatureC(),
				material.getBedTemperatureC(),
				material.getAmbientTemperatureC(),
				material.getDiameterMm(),
				material.getFilamentMultiplier(),
				material.getFeedRateMultiplier(),
				DEFAULT_REMAINING_FILAMENT_MM,
				materialType,
				material.getDisplayColourHex(),
				material.getName());

		return reel;
	}

	/**
	 * Builds the {@code HEAD_EEPROM_DATA} response for the configured head.
	 *
	 * @throws IllegalStateException if no head is configured (callers must check
	 *                                {@link StatusResponse#getHeadEEPROMState} first, as the real
	 *                                protocol does)
	 */
	HeadEEPROMDataResponse head()
	{
		RbxPrintHead printHead = config.getHead();
		if (printHead == null)
			throw new IllegalStateException("No head loaded");

		var heaters = printHead.getNozzleHeaters();
		var nozzles = printHead.getNozzles();
		NozzleHeater heater0 = heaters.isEmpty() ? null : heaters.get(0);
		var nozzle0 = nozzles.isEmpty() ? null : nozzles.get(0);
		var nozzle1 = nozzles.size() < 2 ? null : nozzles.get(1);

		HeadEEPROMDataResponse head = new HeadEEPROMDataResponse();
		head.updateContents(
				printHead.getId(),
				"VIRTUALHEAD00000000" + config.getSerialNumber(),
				heaters.size(),
				heater0 != null ? heater0.getMaximumTemperatureC() : 0f,
				heater0 != null ? heater0.getBeta() : 0f,
				heater0 != null ? heater0.getTcal() : 0f,
				0f, "", 0f, "",
				0f, nozzles.size(),
				nozzle0 != null ? nozzle0.getDefaultXOffsetMm() : 0f,
				nozzle0 != null ? nozzle0.getDefaultYOffsetMm() : 0f,
				nozzle0 != null ? nozzle0.getDefaultZOffsetMm() : 0f,
				nozzle0 != null ? nozzle0.getDefaultBOffsetMm() : 0f,
				nozzle1 != null ? nozzle1.getDefaultXOffsetMm() : 0f,
				nozzle1 != null ? nozzle1.getDefaultYOffsetMm() : 0f,
				nozzle1 != null ? nozzle1.getDefaultZOffsetMm() : 0f,
				nozzle1 != null ? nozzle1.getDefaultBOffsetMm() : 0f);
		return head;
	}

	/** @return the current status plus the head/reel EEPROMs that are present */
	PrinterStateSnapshot snapshot()
	{
		VirtualPrinterConfig current = config;
		return new PrinterStateSnapshot(status(),
				current.getHead() != null ? head() : null,
				current.getReel0() != null ? reel(0) : null,
				current.getReel1() != null ? reel(1) : null);
	}

	/** Feeds gcode to the motion model; @return whether the head position changed. */
	boolean applyGCode(String gcode)
	{
		return motion.apply(gcode);
	}

	/** Replaces the held config — the next read/query command answers from it. */
	void setConfig(VirtualPrinterConfig config)
	{
		this.config = config;
	}

	VirtualPrinterConfig getConfig()
	{
		return config;
	}
}
