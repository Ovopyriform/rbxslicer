package org.rbxslicer.project.api;

import java.nio.file.Path;

/**
 * The file a leaf model's content was derived from, when the leaf does not hold that file itself —
 * e.g. a STEP solid stored as the STL it was tessellated into. The project keeps both, so the
 * geometry can always be re-read from the source. Like a leaf's own content it is reached either on
 * the base filesystem or inside the {@code .rbxproj} archive; read it with
 * {@link IProjectModel#openOriginal()}.
 *
 * @param sourcePath the file on the base filesystem; {@code null} when rebuilt from an archive
 * @param entryPath path within the {@code .rbxproj} archive; {@code null} until first saved
 * @param contentHash SHA-256 hex of the file; {@code null} until first saved
 * @param part which part of the file this leaf came from — for STEP, its index in
 *        {@code StepMeshReader.readParts}, or {@link #WHOLE_FILE}
 */
public record ModelOriginal(Path sourcePath, String entryPath, String contentHash, int part)
{
	/** The {@code part} of a leaf holding the whole file's geometry. */
	public static final int WHOLE_FILE = -1;
}
