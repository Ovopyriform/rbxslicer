package org.rbxslicer.postprocessor.parse;

/**
 * Carry-over state threaded between layers. Legacy creates a fresh parser instance per layer
 * (`PostProcessor.java:577`) but explicitly injects exactly four fields from the previous
 * layer's result before parsing the next (`:592-597`): the starting line number, the feedrate in
 * force, the current object, and the current section. Legacy let the X/Y position implicitly
 * reset to 0 at the start of every layer; that is a real bug for a layer whose first move is
 * Z-only (Cura's Z-hop on a tool switch at a layer boundary), which then rendered as a travel to
 * {@code X0 Y0} — see {@code PORTING_LEDGER.md}. X/Y are therefore carried forward here as well.
 * So is the head height: a layer whose own body holds no Z move (its Z move sits at the end of
 * the layer before) otherwise reported {@code ;LAYER:n height:0.000}. The layer height itself is
 * still derived per layer, from the head height at the layer's last extrusion, as in legacy.
 *
 * @param startingLineNumber the {@code gCodeLineNumber} counter to continue from.
 * @param feedrateInForce the last feedrate seen, used when a movement line omits {@code F}.
 * @param currentObject the last object/tool number seen, or {@code -1} if none yet (matches
 * legacy's sentinel).
 * @param currentSection the last section designator seen (one of the seven designator constants),
 * or {@code null} if none yet.
 * @param currentX the last X position seen, used when a movement line omits {@code X}.
 * @param currentY the last Y position seen, used when a movement line omits {@code Y}.
 * @param currentZ the last head height seen, the height of a layer that holds no Z move of its own.
 */
public record LayerParseState(int startingLineNumber, double feedrateInForce, int currentObject, String currentSection,
		double currentX, double currentY, double currentZ)
{
	/** The state a fresh, first-layer parse starts from. */
	public static LayerParseState initial()
	{
		return new LayerParseState(0, -1, -1, null, 0, 0, 0);
	}
}
