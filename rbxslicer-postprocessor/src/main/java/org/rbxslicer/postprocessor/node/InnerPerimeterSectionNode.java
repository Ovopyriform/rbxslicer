package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:WALL-INNER} section — one of the two perimeter section types the nozzle-close
 * decision tree branches on (§6/§7 of {@code GCODE_POSTPROCESSING.md}). Ported verbatim from the
 * legacy {@code nodes.InnerPerimeterSectionNode}, including <b>Q-e</b> (see
 * {@link FillSectionNode} for the shared explanation).
 */
public class InnerPerimeterSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:WALL-INNER";

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append(designator);
		stringToOutput.append(' ');
		stringToOutput.append(getCommentText());
		return designator;
	}
}
