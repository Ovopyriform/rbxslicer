package org.rbxslicer.postprocessor.parse;

/**
 * Thrown when a layer buffer cannot be parsed. Replaces the legacy behaviour of a bare
 * {@code RuntimeException("Parsing failure")} with no offset or diagnostics (§4 of
 * {@code GCODE_POSTPROCESSING.md}, ledger row P-01..P-05 context) — every throw site here
 * reports the layer number, the 0-based line offset within the layer buffer, and the exact line
 * text that failed to classify.
 */
public class GCodeParseException extends RuntimeException
{
	private final int layerNumber;
	private final int lineOffset;
	private final String line;

	public GCodeParseException(int layerNumber, int lineOffset, String line, String reason)
	{
		super("Layer " + layerNumber + ", line " + lineOffset + ": " + reason + " — \"" + line + "\"");
		this.layerNumber = layerNumber;
		this.lineOffset = lineOffset;
		this.line = line;
	}

	public int getLayerNumber()
	{
		return layerNumber;
	}

	/** 0-based offset of the failing line within its layer buffer (the {@code ;LAYER:} line is offset 0). */
	public int getLineOffset()
	{
		return lineOffset;
	}

	public String getLine()
	{
		return line;
	}
}
