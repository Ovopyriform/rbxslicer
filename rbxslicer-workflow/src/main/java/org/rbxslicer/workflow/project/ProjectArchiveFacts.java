package org.rbxslicer.workflow.project;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.rbxslicer.project.GeometryHasher;
import org.rbxslicer.project.RbxprojFile;
import org.rbxslicer.project.data.GcodeSettingsData;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementsData;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reads archive-level facts a live {@link org.rbxslicer.project.api.IProject} doesn't expose —
 * {@link GeometryHasher#hash} needs the raw {@link PlacementsData}/{@link ModelsManifest} the
 * writer stored, not a reconstruction from the in-memory tree (a reconstruction that drifts from
 * what was actually written would produce a permanent false "stale" — see this module's CLAUDE.md
 * "Staleness" section). Callers must have already written the archive's current state (e.g. via
 * {@code RbxprojWriter.write}) before calling {@link #geometryHash} — this class only reads.
 */
public final class ProjectArchiveFacts
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private ProjectArchiveFacts()
	{
	}

	/** @throws IOException if the archive can't be opened, or is missing placements/manifest data */
	public static String geometryHash(Path rbxprojPath) throws IOException
	{
		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath))
		{
			PlacementsData placements = read(zip, RbxprojFile.PLACEMENTS_JSON_ENTRY, PlacementsData.class);
			ModelsManifest manifest = read(zip, RbxprojFile.MODELS_MANIFEST_ENTRY, ModelsManifest.class);
			return GeometryHasher.hash(placements, manifest);
		}
	}

	/** @return the previously cached slice's settings snapshot, or empty if none is cached (or the archive doesn't exist yet) */
	public static Optional<GcodeSettingsData> readCachedSettings(Path rbxprojPath)
	{
		try (FileSystem zip = FileSystems.newFileSystem(rbxprojPath))
		{
			Path entry = zip.getPath(RbxprojFile.GCODE_SETTINGS_ENTRY);
			if (!Files.exists(entry))
				return Optional.empty();
			return Optional.of(MAPPER.readValue(Files.readAllBytes(entry), GcodeSettingsData.class));
		}
		catch (IOException e)
		{
			return Optional.empty();
		}
	}

	private static <T> T read(FileSystem zip, String entry, Class<T> type) throws IOException
	{
		return MAPPER.readValue(Files.readAllBytes(zip.getPath(entry)), type);
	}
}
