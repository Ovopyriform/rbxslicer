package org.rbxslicer.postprocessor.node.provider;

/**
 * The optional inline comment carried by every {@link org.rbxslicer.postprocessor.node.GCodeEventNode}.
 * Ported verbatim from the legacy {@code providers.Comment}. Note this is deliberately not
 * {@link IRenderable} — {@link #renderComments()} is a distinct, differently-named method,
 * matching the legacy asymmetry.
 */
public final class Comment
{
	private String comment = "";

	public Comment()
	{
	}

	public Comment(String comment)
	{
		this.comment = comment;
	}

	public String getComment()
	{
		return comment;
	}

	public void setComment(String comment)
	{
		this.comment = comment;
	}

	public void appendComment(String comment)
	{
		this.comment += " " + comment;
	}

	/** @return {@code ""} if empty, else {@code ";" + comment} — the rendered GCode-comment form. */
	public String renderComments()
	{
		StringBuilder stringToReturn = new StringBuilder();
		if (getComment().length() > 0)
		{
			stringToReturn.append(";");
			stringToReturn.append(getComment());
		}

		return stringToReturn.toString();
	}

	public Comment copy()
	{
		Comment newNode = new Comment();
		newNode.comment = this.comment;

		return newNode;
	}
}
