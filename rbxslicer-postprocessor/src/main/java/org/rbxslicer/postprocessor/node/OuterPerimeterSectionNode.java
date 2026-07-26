package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:WALL-OUTER} section — the other perimeter section type the nozzle-close decision
 * tree branches on (§6/§7 of {@code GCODE_POSTPROCESSING.md}). Ported verbatim from the legacy
 * {@code nodes.OuterPerimeterSectionNode}, including <b>Q-e</b> (see {@link FillSectionNode} for
 * the shared explanation).
 */
public class OuterPerimeterSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:WALL-OUTER";

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append(designator);
		stringToOutput.append(getCommentText());
		return designator;
	}
}
