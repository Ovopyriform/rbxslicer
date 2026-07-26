package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:SKIRT} section. Ported verbatim from the legacy {@code nodes.SkirtSectionNode},
 * including <b>Q-e</b> (see {@link FillSectionNode} for the shared explanation). Note this
 * designator is the one omitted from {@code NotASection()}/{@code CommentDirective()}'s guards
 * in the legacy grammar (P-05, fixed in the M2 parser) — unrelated to Q-e, which is a rendering
 * quirk on the output side.
 */
public class SkirtSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:SKIRT";

	@Override
	public String renderForOutput()
	{
		StringBuilder stringToOutput = new StringBuilder();
		stringToOutput.append(designator);
		stringToOutput.append(getCommentText());
		return designator;
	}
}
