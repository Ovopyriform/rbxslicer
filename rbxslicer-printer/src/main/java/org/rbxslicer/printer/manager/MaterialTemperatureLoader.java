package org.rbxslicer.printer.manager;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.rbxslicer.printer.manager.PrintJobRequest.FilamentFit;
import org.rbxslicer.printer.manager.PrintJobRequest.MaterialTemperatures;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.SetTemperatures;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * Loads a print job's own material temperatures into the firmware before the job streams, so the
 * bare heater commands the post-processor and macros emit ({@code M139}, {@code M103}, {@code M104 S},
 * {@code M140}, …) heat to the material the user sliced with rather than to whatever is on the reel.
 *
 * <p>Those commands turn a heater on at its <em>present</em> target, and the firmware fills the
 * present targets from the reel EEPROM (startup, a reel or head appearing, a reel EEPROM write, job
 * end/abort — {@code Robox-Firmware/src/eeprom.c:446-455,567}, {@code gcode.c:607,650}). A material
 * the user edited in the library is therefore invisible to the printer unless the host sends its
 * values, which legacy did via {@code SET_TEMPERATURES} in {@code HardwarePrinter.printProject}.
 * The targets stay until the job ends, when the firmware reloads the reel's own.
 *
 * <p>Nozzle routing mirrors the firmware's reel loading ({@code heaters.c:738-806}): with a
 * dual-material head nozzle 0 takes extruder D's material (the plumbing is swapped), otherwise
 * extruder E's; nozzle 1 always takes extruder E's. An extruder with no {@link MaterialTemperatures}
 * — the caller passes none for an extruder the job doesn't print with — leaves its targets as the
 * printer reports them now; with none at all nothing is sent.
 *
 * <p>The bed and the chamber are shared, so two materials must agree on one value. The bed takes
 * the <em>higher</em> of the materials' (both the normal and the first-layer target). The chamber
 * takes the <em>lower</em>: it is not a heater but the setpoint of the ambient fan, run inverted
 * because "fan is a cooler, not a heater" ({@code heaters.c:551}), so a lower value cools more —
 * the safe side for the more heat-sensitive material. That is legacy's choice when it sent its own targets
 * ({@code HardwarePrinter.java:1846-1848}); the firmware's reel loading ({@code heaters.c:830-838})
 * takes the higher for both, which is what a printer does when the host sends nothing.
 *
 * <p><b>Not ported — legacy's PLA override.</b> When a job used both extruders with different
 * materials and either was PLA, legacy forced the bed and chamber to the <em>PLA</em> reel's values
 * instead ({@code HardwarePrinter.java:1827-1843}, "a specific hack for issues with PLA softening in
 * the bowden tube", flagged there as a TODO to remove once handling is material-specific), and
 * forced the override on even when the library matched the reel. Here the bed/chamber rule above
 * applies to PLA like any other material, so a PLA + ABS print gets the ABS bed and the PLA chamber.
 * Whether to reinstate it is a policy decision, deliberately left open.
 *
 * <p><b>Ordering contract:</b> call after {@link FilamentScalarNeutraliser#neutralise} and before the
 * job streams, and after any reel/head EEPROM interaction — a reel EEPROM write reloads the reel's
 * own targets over these.
 */
final class MaterialTemperatureLoader
{
	private MaterialTemperatureLoader()
	{
	}

	/**
	 * @param channel the target printer's comms channel
	 * @param state   the printer's current state — supplies the head type and the targets left
	 *                unchanged for a slot no material covers
	 * @param e       extruder E's filament
	 * @param d       extruder D's filament
	 * @return a future that completes once the printer acknowledged the targets (immediately, with
	 *         nothing sent, if neither extruder has temperatures); fails if the ack carries a
	 *         firmware error, or with {@link IllegalArgumentException} — nothing sent — if a target is
	 *         above what the fitted head, the bed or the chamber allows
	 */
	static CompletableFuture<Void> load(PrinterCommsChannel channel, PrinterState state, FilamentFit e, FilamentFit d)
	{
		Targets targets;
		try
		{
			targets = plan(state, e, d);
		}
		catch (IllegalArgumentException ex)
		{
			return CompletableFuture.failedFuture(ex);
		}
		if (targets == null)
			return CompletableFuture.completedFuture(null);

		SetTemperatures packet = (SetTemperatures) RoboxTxPacketFactory.createPacket(TxPacketTypeEnum.SET_TEMPERATURES);
		packet.setTemperatures(targets.nozzle0FirstLayer, targets.nozzle0, targets.nozzle1FirstLayer, targets.nozzle1,
				targets.bedFirstLayer, targets.bed, targets.ambient);
		return PrinterSubsystem.sendAcked(channel, packet, "material temperatures");
	}

	/**
	 * The seven targets {@code SET_TEMPERATURES} carries, or {@code null} if neither extruder has
	 * temperatures to load.
	 *
	 * @throws IllegalArgumentException if a target is above its limit
	 */
	static Targets plan(PrinterState state, FilamentFit e, FilamentFit d)
	{
		MaterialTemperatures forE = e.temperatures();
		MaterialTemperatures forD = d.temperatures();
		if (forE == null && forD == null)
			return null;

		RbxPrintHead head = state.getHead().getHead().orElse(null);
		boolean dualMaterial = head != null && head.getType() == HeadType.DUAL_MATERIAL_HEAD;

		MaterialTemperatures forNozzle0 = dualMaterial ? forD : forE;
		MaterialTemperatures forNozzle1 = forE;

		Targets targets = new Targets();
		HeaterState nozzle0 = state.getNozzle0();
		HeaterState nozzle1 = state.getNozzle1();
		targets.nozzle0 = forNozzle0 != null ? forNozzle0.nozzleC() : nozzle0.getTargetTemperature();
		targets.nozzle0FirstLayer = forNozzle0 != null ? forNozzle0.firstLayerNozzleC() : nozzle0.getFirstLayerTargetTemperature();
		targets.nozzle1 = forNozzle1 != null ? forNozzle1.nozzleC() : nozzle1.getTargetTemperature();
		targets.nozzle1FirstLayer = forNozzle1 != null ? forNozzle1.firstLayerNozzleC() : nozzle1.getFirstLayerTargetTemperature();

		List<MaterialTemperatures> materials = Stream.of(forE, forD).filter(Objects::nonNull).toList();
		targets.bed = materials.stream().mapToInt(MaterialTemperatures::bedC).max().getAsInt();
		targets.bedFirstLayer = materials.stream().mapToInt(MaterialTemperatures::firstLayerBedC).max().getAsInt();
		targets.ambient = materials.stream().mapToInt(MaterialTemperatures::ambientC).min().getAsInt();

		if (head != null)
		{
			List<NozzleHeater> heaters = head.getNozzleHeaters();
			requireWithin("Nozzle 0", targets.nozzle0, heaters, 0);
			requireWithin("Nozzle 0 first layer", targets.nozzle0FirstLayer, heaters, 0);
			requireWithin("Nozzle 1", targets.nozzle1, heaters, 1);
			requireWithin("Nozzle 1 first layer", targets.nozzle1FirstLayer, heaters, 1);
		}
		requireAtMost("Bed", targets.bed, PrinterSubsystem.MAX_BED_TARGET_C);
		requireAtMost("Bed first layer", targets.bedFirstLayer, PrinterSubsystem.MAX_BED_TARGET_C);
		requireAtMost("Chamber", targets.ambient, PrinterSubsystem.MAX_AMBIENT_TARGET_C);
		return targets;
	}

	/** A nozzle the head lacks is skipped: the firmware ignores its target. */
	private static void requireWithin(String what, double celsius, List<NozzleHeater> heaters, int index)
	{
		if (index < heaters.size())
			requireAtMost(what, celsius, heaters.get(index).getMaximumTemperatureC());
	}

	private static void requireAtMost(String what, double celsius, int max)
	{
		if (celsius > max)
			throw new IllegalArgumentException(what + " target above the " + max + "°C maximum: " + celsius);
	}

	/** The seven {@code SET_TEMPERATURES} targets, °C. */
	static final class Targets
	{
		double nozzle0;
		double nozzle0FirstLayer;
		double nozzle1;
		double nozzle1FirstLayer;
		double bed;
		double bedFirstLayer;
		double ambient;
	}
}
