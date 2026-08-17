package org.rbxslicer.mesh;

import java.io.IOException;

/**
 * A mesh file could not be parsed — truncated data, a triangle count that disagrees with the
 * file's actual length, or content that is neither valid binary nor valid ASCII STL.
 *
 * <p>Extends {@link IOException} (not {@link RuntimeException}) so callers reading a mesh file
 * see one checked failure mode, matching {@link org.rbxslicer.project.api.IProjectModel#openContent}'s
 * own {@code throws IOException} contract.
 */
public class MeshFormatException extends IOException
{
	public MeshFormatException(String message)
	{
		super(message);
	}

	public MeshFormatException(String message, Throwable cause)
	{
		super(message, cause);
	}
}
