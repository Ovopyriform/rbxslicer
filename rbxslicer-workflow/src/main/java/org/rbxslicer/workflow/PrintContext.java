package org.rbxslicer.workflow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.material.MaterialLibraryManager;

/**
 * The hardware inputs a slice needs, decoupled from live printer comms — everything downstream
 * of this record takes a {@link PrintContext}, not a {@code RegisteredPrinter}, so the whole
 * workflow is unit-testable with no printer, no comms, no {@code PrinterManager}.
 *
 * @param printerModelId {@code org.rbxslicer.printer.definition.RbxPrinter} id, e.g. {@code "RBX01"}
 * @param printer resolved hardware definition — bed dimensions
 * @param head resolved head definition — nozzles, valves, type
 * @param materialsByExtruder one entry per extruder, in extruder order (index 0 = extruder E,
 *        index 1 = extruder D); a {@code null} slot means that extruder has no reel loaded/resolved
 * @param eFitted whether the E extruder is physically fitted
 * @param dFitted whether the D extruder is physically fitted
 * @param safetyFeaturesRequired a job-scoped user preference with no print-profile counterpart —
 *        mirrors {@code PostProcessor}'s own constructor parameter of the same name
 */
public record PrintContext(
		String printerModelId,
		RbxPrinter printer,
		RbxPrintHead head,
		List<RbxMaterial> materialsByExtruder,
		boolean eFitted,
		boolean dFitted,
		boolean safetyFeaturesRequired)
{
	public PrintContext
	{
		// List.copyOf rejects null elements, but a null slot (no reel loaded) is meaningful here.
		materialsByExtruder = Collections.unmodifiableList(new ArrayList<>(materialsByExtruder));
	}

	/**
	 * @param printer a connected/known printer — must have a resolved {@link RbxPrinter}
	 *        definition and an attached head resolved to a real {@link RbxPrintHead}
	 * @param materialLibrary resolves each loaded reel's {@code filamentId} to a full
	 *        {@link RbxMaterial}; an unresolvable or absent reel yields a {@code null} slot
	 * @param safetyFeaturesRequired the caller's job-scoped safety-features preference
	 * @throws IllegalStateException if the printer has no resolved hardware definition, no
	 *         head attached/resolved, or no fitted extruder with a resolvable material
	 */
	public static PrintContext fromRegisteredPrinter(RegisteredPrinter printer, MaterialLibraryManager materialLibrary,
			boolean safetyFeaturesRequired)
	{
		RbxPrinter definition = printer.getDefinition()
				.orElseThrow(() -> new IllegalStateException("No hardware definition for printer " + printer.getIdentity()));

		PrinterState state = printer.getState();
		RbxPrintHead head = state.getHead().getHead()
				.orElseThrow(() -> new IllegalStateException("No print head attached/resolved for printer " + printer.getIdentity()));

		List<RbxMaterial> materials = new ArrayList<>();
		materials.add(resolveMaterial(state.getReel0(), materialLibrary));
		materials.add(resolveMaterial(state.getReel1(), materialLibrary));

		// A printer that hasn't been polled yet (e.g. a remembered network printer that is offline) is seeded
		// with its last head and reels but reports no extruders at all; treat a remembered reel as its extruder
		// being fitted, as a virtual printer does, or a dual-material head has "no available extruders".
		boolean eFitted = state.isExtruderEPresent() || hasFilament(state.getReel0());
		boolean dFitted = state.isExtruderDPresent() || hasFilament(state.getReel1());

		boolean hasMaterial = (eFitted && materials.get(0) != null) || (dFitted && materials.get(1) != null);
		if (!hasMaterial)
			throw new IllegalStateException("No material loaded for printer " + printer.getIdentity());

		return new PrintContext(printer.getDiscoveredPrinter().getModel(), definition, head, materials,
				eFitted, dFitted, safetyFeaturesRequired);
	}

	private static boolean hasFilament(ReelState reel)
	{
		return reel != null && reel.getFilamentId() != null && !reel.getFilamentId().isBlank();
	}

	private static RbxMaterial resolveMaterial(ReelState reel, MaterialLibraryManager materialLibrary)
	{
		if (reel == null || reel.getFilamentId() == null || reel.getFilamentId().isBlank())
			return null;
		return materialLibrary.findById(reel.getFilamentId()).orElse(null);
	}

	/**
	 * The index of the nozzle that prints a model assigned to {@code extruder} (0 = E, 1 = D — legacy's
	 * fixed {@code Extruder.getExtruderLetterForNumber} convention) on {@code head}. A nozzle index is
	 * also the CuraEngine extruder train that nozzle is sliced as, and the {@code T} number
	 * {@code rbxslicer-postprocessor} reads back out of the gcode, so every consumer must agree on it.
	 * A head with no nozzle fed by that extruder (e.g. a single-nozzle head on a model assigned to D)
	 * falls back to nozzle {@code 0} rather than naming a train the engine doesn't have.
	 */
	public static int nozzleIndexForExtruder(RbxPrintHead head, int extruder)
	{
		return head.getNozzleIndexForExtruder(extruder == 1 ? "D" : "E").orElse(0);
	}

	/** The material loaded for extruder {@code index}, or empty if none is loaded/resolved. */
	public java.util.Optional<RbxMaterial> material(int index)
	{
		if (index < 0 || index >= materialsByExtruder.size())
			return java.util.Optional.empty();
		return java.util.Optional.ofNullable(materialsByExtruder.get(index));
	}

	/** Convenience: the {@link MaterialType} loaded for extruder {@code index}, or {@code null}. */
	@SuppressWarnings("null")
	public MaterialType materialType(int index)
	{
		return material(index).map(RbxMaterial::getMaterial).orElse(null);
	}
}
