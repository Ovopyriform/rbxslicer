package org.rbxslicer.material.migrate;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.rbxslicer.material.LegacyRoboxFilamentReader;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.material.RbxMaterialCodec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One-time migration tool: converts every legacy {@code .roboxfilament} file in a source
 * directory to {@code .rbxmaterial} JSON in an output directory, plus an {@code index.json}
 * listing the emitted file names (classpath resources inside a jar can't be directory-listed,
 * so {@link org.rbxslicer.material.MaterialLibraryManager} reads this index to find them).
 *
 * <p>Run once to (re-)generate the bundled default set under
 * {@code src/main/resources/materials}; the output is committed to source control, not
 * generated at build or run time.
 *
 * <p>Usage: {@code java ... LegacyFilamentMigrator <sourceDir> <outputDir>}
 */
public final class LegacyFilamentMigrator
{
	private static final String LEGACY_EXTENSION = ".roboxfilament";
	private static final String NEW_EXTENSION = ".rbxmaterial";
	private static final String INDEX_FILE_NAME = "index.json";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private LegacyFilamentMigrator()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: LegacyFilamentMigrator <sourceDir> <outputDir>");
			System.exit(1);
			return;
		}

		Path sourceDir = Path.of(args[0]);
		Path outputDir = Path.of(args[1]);
		int count = migrate(sourceDir, outputDir);
		System.out.println("Migrated " + count + " legacy filament(s) from " + sourceDir + " to " + outputDir);
	}

	/**
	 * @param sourceDir directory containing {@code *.roboxfilament} files (scanned non-recursively)
	 * @param outputDir directory to write {@code <id>.rbxmaterial} files and {@code index.json} into
	 * @return number of files migrated
	 */
	public static int migrate(Path sourceDir, Path outputDir) throws IOException
	{
		Files.createDirectories(outputDir);
		List<String> emittedFileNames = new ArrayList<>();

		try (DirectoryStream<Path> stream = Files.newDirectoryStream(sourceDir, "*" + LEGACY_EXTENSION))
		{
			for (Path legacyFile : stream)
			{
				RbxMaterial material = LegacyRoboxFilamentReader.read(legacyFile);
				String fileName = material.getId() + NEW_EXTENSION;
				RbxMaterialCodec.write(material, outputDir.resolve(fileName));
				emittedFileNames.add(fileName);
			}
		}

		Collections.sort(emittedFileNames);
		INDEX_MAPPER.writeValue(outputDir.resolve(INDEX_FILE_NAME).toFile(), emittedFileNames);

		return emittedFileNames.size();
	}
}
