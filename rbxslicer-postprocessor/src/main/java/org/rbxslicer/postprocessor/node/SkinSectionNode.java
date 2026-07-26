package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:SKIN} section. Ported verbatim from the legacy {@code nodes.SkinSectionNode},
 * including <b>Q-e</b> (see {@link FillSectionNode} for the shared explanation).
 */
public class SkinSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:SKIN";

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
