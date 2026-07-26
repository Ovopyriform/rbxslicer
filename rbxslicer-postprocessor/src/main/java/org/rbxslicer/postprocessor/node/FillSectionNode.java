package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A {@code ;TYPE:FILL} section. Ported verbatim from the legacy {@code nodes.FillSectionNode},
 * including <b>Q-e</b>: {@link #renderForOutput()} builds a {@code StringBuilder} with the
 * designator plus this section's comment, then returns the bare {@code designator} constant,
 * discarding the built string — section comments never reach output. Kept deliberately for
 * golden-diff fidelity; see {@code PORTING_LEDGER.md} Q-e.
 */
public class FillSectionNode extends SectionNode implements IRenderable
{
	public static final String designator = ";TYPE:FILL";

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
