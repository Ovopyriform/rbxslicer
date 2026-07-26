package org.rbxslicer.postprocessor.parse;

/**
 * Carry-over state threaded between layers. Legacy creates a fresh parser instance per layer
 * (`PostProcessor.java:577`) but explicitly injects exactly four fields from the previous
 * layer's result before parsing the next (`:592-597`): the starting line number, the feedrate in
 * force, the current object, and the current section. Everything else (X/Y position, head
 * height, layer height) implicitly resets to its Java default at the start of every layer — that
 * reset is legacy behaviour, not a bug, and is preserved here by simply not carrying those
 * fields forward.
 *
 * @param startingLineNumber the {@code gCodeLineNumber} counter to continue from.
 * @param feedrateInForce the last feedrate seen, used when a movement line omits {@code F}.
 * @param currentObject the last object/tool number seen, or {@code -1} if none yet (matches
 * legacy's sentinel).
 * @param currentSection the last section designator seen (one of the seven designator constants),
 * or {@code null} if none yet.
 */
public record LayerParseState(int startingLineNumber, double feedrateInForce, int currentObject, String currentSection)
{
	/** The state a fresh, first-layer parse starts from. */
	public static LayerParseState initial()
	{
		return new LayerParseState(0, -1, -1, null);
	}
}
