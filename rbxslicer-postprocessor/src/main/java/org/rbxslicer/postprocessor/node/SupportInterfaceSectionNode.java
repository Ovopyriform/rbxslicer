package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:SUPPORT-INTERFACE} section. Must be tried before {@link SupportSectionNode} in
 * the parser's any-section dispatch so {@code ;TYPE:SUPPORT-INTERFACE} isn't mis-matched as
 * {@code ;TYPE:SUPPORT} (§4 of {@code GCODE_POSTPROCESSING.md}). Ported verbatim from the legacy
 * {@code nodes.SupportInterfaceSectionNode}, including <b>Q-e</b> (see {@link FillSectionNode}
 * for the shared explanation).
 */
public class SupportInterfaceSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:SUPPORT-INTERFACE";

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append(designator);
		stringToOutput.append(getCommentText());
		return designator;
	}
}
