package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:SUPPORT} section. Ported verbatim from the legacy {@code nodes.SupportSectionNode},
 * including <b>Q-e</b> (see {@link FillSectionNode} for the shared explanation).
 */
public class SupportSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:SUPPORT";

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append(designator);
		stringToOutput.append(getCommentText());
		return designator;
	}
}
