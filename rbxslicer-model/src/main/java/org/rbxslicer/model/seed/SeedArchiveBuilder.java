package org.rbxslicer.model.seed;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

/**
 * One-time, manually-run tool that packs a directory of sample model files into a
 * {@code models.rbxmlib} archive, tagging each with {@link ModelLibraryManager#BUNDLED_CATEGORY}.
 * Its committed <em>output</em> — {@code src/main/resources/models/models.rbxmlib} — is what
 * ships; this tool is not run at build time. Parallels the sibling library modules'
 * {@code migrate.Legacy*Migrator} tools, except there is no legacy model catalog to convert —
 * this builds the seed archive directly from raw sample files.
 *
 * <p>Bundled models' {@code dateAdded} is stamped at build time and carries no meaning as a user
 * action (see {@link RbxModel} field doc).
 */
public final class SeedArchiveBuilder
{
	private SeedArchiveBuilder()
	{
	}

	/**
	 * @param sourceDir      directory of sample model files (non-recursive)
	 * @param outputArchive  path to write the resulting {@code .rbxmlib} archive to (overwritten if present)
	 * @return number of models packed
	 */
	public static int build(Path sourceDir, Path outputArchive) throws IOException
	{
		Files.deleteIfExists(outputArchive);

		int count = 0;
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(sourceDir, Files::isRegularFile))
		{
			for (Path sourceFile : stream)
			{
				String originalFileName = sourceFile.getFileName().toString();
				String id = "SAMPLE-" + baseNameOf(originalFileName).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-");

				RbxModel model = new RbxModel(id, originalFileName, baseNameOf(originalFileName),
						"Bundled sample model.", List.of(ModelLibraryManager.BUNDLED_CATEGORY),
						extensionOf(originalFileName), Files.size(sourceFile), Instant.now().toString(), null, null, null);

				RbxmlibArchive.addModel(outputArchive, model, sourceFile);
				count++;
			}
		}

		// The bundled archive is opened via ModelLibrary.openBundled(), which always uses the
		// fixed ModelLibrary.BUNDLED_ID rather than reading this manifest field back — see that
		// method's javadoc. Stamped here anyway so a regenerated archive's manifest.json is
		// consistent with what every other library's manifest carries, if this is ever inspected
		// directly or the bundled-library-identity decision changes later.
		RbxmlibArchive.setLibraryId(outputArchive, ModelLibrary.BUNDLED_ID);
		RbxmlibArchive.setColour(outputArchive, ModelLibrary.BUNDLED_COLOUR);

		return count;
	}

	private static String extensionOf(String fileName)
	{
		int dot = fileName.lastIndexOf('.');
		return dot < 0 || dot == fileName.length() - 1 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	private static String baseNameOf(String fileName)
	{
		int dot = fileName.lastIndexOf('.');
		return dot <= 0 ? fileName : fileName.substring(0, dot);
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: SeedArchiveBuilder <sourceDir> <outputArchive>");
			System.exit(1);
		}

		int count = build(Path.of(args[0]), Path.of(args[1]));
		System.out.println("Packed " + count + " sample model(s) into " + args[1]);
	}
}
