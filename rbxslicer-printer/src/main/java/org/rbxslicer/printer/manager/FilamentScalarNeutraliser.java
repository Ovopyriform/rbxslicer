package org.rbxslicer.printer.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.SetDFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetDFilamentInfo;
import org.rbxslicer.printer.protocol.packet.tx.SetEFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetEFilamentInfo;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;

/**
 * Neutralises the E/D extruder's live firmware-side {@code filament_multiplier}/
 * {@code feed_rate_multiplier} back to {@code 1.0} before a job streams.
 *
 * <p>{@code rbxslicer-workflow}'s slice pipeline now bakes a material's calibration scalars
 * ({@code RbxMaterial.getFilamentMultiplier()}/{@code getFeedRateMultiplier()}) directly into the
 * sliced gcode — see {@code org.rbxslicer.workflow.settings.MaterialSettingsOverlay.applyMaterialScalars}.
 * Robox firmware independently applies its own copy of those same scalars to every E/D and F word
 * it parses ({@code Robox-Firmware/src/position.c:198-233}), auto-loaded from the reel EEPROM
 * whenever a reel or head EEPROM appears, whenever the host writes a reel EEPROM, and at job
 * end/abort ({@code eeprom.c:455,568}, {@code gcode.c:608,651}). Left alone, a print applies the
 * multiplier twice (e.g. two 0.95 reels compound to 0.9025). There is no M-code for this —
 * {@code SET_E/D_FILAMENT_INFO} (0xC8/0xC9) and {@code SET_E/D_FEED_RATE_MULTIPLIER} (0xC7/0xC4)
 * are the only way to override it, and they only change firmware's live RAM copy, never the reel
 * EEPROM itself ({@code position.c:748-768}).
 *
 * <p><b>Ordering contract:</b> call this immediately before streaming a job, after any reel/head
 * EEPROM interaction — a later EEPROM event reloads the reel's own (non-neutral) values over top
 * of this. A mid-print remaining-filament update does not reload (it goes through
 * {@code write_eeprom_float}, which triggers no reel-info reload), so a neutralisation sent at
 * print start survives the whole print. {@code PrinterSubsystem#startPrintJob} calls it for every
 * print job, immediately before streaming (USB) or before telling a Root to print (network) —
 * anything else that streams a print job must do the same. Macro jobs deliberately do not.
 *
 * <p>Legacy never needed this: {@code HardwarePrinter.printProject}
 * (openautomaker-base) pushed the material's real scalars to firmware at print start instead of
 * baking them into gcode, so firmware and gcode always agreed by construction.
 */
public final class FilamentScalarNeutraliser
{
	private static final double NEUTRAL = 1.0;

	private FilamentScalarNeutraliser()
	{
	}

	/**
	 * @param channel the target printer's comms channel
	 * @param eDiameterMm real filament diameter (mm) loaded on extruder E; ignored if
	 *        {@code eFitted} is {@code false}
	 * @param eFitted whether extruder E is fitted and should receive the two E packets
	 * @param dDiameterMm real filament diameter (mm) loaded on extruder D; ignored if
	 *        {@code dFitted} is {@code false}
	 * @param dFitted whether extruder D is fitted and should receive the two D packets
	 * @return a future that completes once every applicable packet's exchange has completed, or
	 *         exceptionally if any one of them failed
	 */
	public static CompletableFuture<Void> neutralise(PrinterCommsChannel channel,
			double eDiameterMm, boolean eFitted, double dDiameterMm, boolean dFitted)
	{
		List<CompletableFuture<?>> sent = new ArrayList<>(4);

		if (eFitted)
		{
			SetEFilamentInfo filamentInfo = (SetEFilamentInfo) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_E_FILAMENT_INFO);
			filamentInfo.setFilamentInfo(eDiameterMm, NEUTRAL);
			sent.add(channel.send(filamentInfo));

			SetEFeedRateMultiplier feedRate = (SetEFeedRateMultiplier) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_E_FEED_RATE_MULTIPLIER);
			feedRate.setFeedRateMultiplier(NEUTRAL);
			sent.add(channel.send(feedRate));
		}

		if (dFitted)
		{
			SetDFilamentInfo filamentInfo = (SetDFilamentInfo) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_D_FILAMENT_INFO);
			filamentInfo.setFilamentInfo(dDiameterMm, NEUTRAL);
			sent.add(channel.send(filamentInfo));

			SetDFeedRateMultiplier feedRate = (SetDFeedRateMultiplier) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_D_FEED_RATE_MULTIPLIER);
			feedRate.setFeedRateMultiplier(NEUTRAL);
			sent.add(channel.send(feedRate));
		}

		return CompletableFuture.allOf(sent.toArray(new CompletableFuture[0]));
	}
}
