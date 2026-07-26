package org.rbxslicer.postprocessor.node;

import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * A whole-line GCode comment (a {@code ;...} line with no other content). Ported verbatim from
 * the legacy {@code nodes.CommentNode}.
 */
public class CommentNode extends GCodeEventNode implements IRenderable
{
	public CommentNode(String comment)
	{
		setCommentText(comment);
	}

	@Override
	public String renderForOutput()
	{
		return getCommentText();
	}
}
