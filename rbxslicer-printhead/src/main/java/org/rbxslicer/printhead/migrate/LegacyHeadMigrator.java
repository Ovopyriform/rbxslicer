package org.rbxslicer.printhead.migrate;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printhead.LegacyRoboxHeadReader;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.RbxPrintHeadCodec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One-time migration tool: converts every legacy {@code .roboxhead} file in a source directory to
 * {@code .rbxprinthead} JSON in an output directory, plus an {@code index.json} listing the
 * emitted file names (classpath resources inside a jar can't be directory-listed, so
 * {@link org.rbxslicer.printhead.PrintHeadLibraryManager} reads this index to find them).
 *
 * <p>Run once to (re-)generate the bundled default set under
 * {@code src/main/resources/printheads}; the output is committed to source control, not
 * generated at build or run time.
 *
 * <p>Usage: {@code java ... LegacyHeadMigrator <sourceDir> <outputDir>}
 */
public final class LegacyHeadMigrator
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String LEGACY_EXTENSION = ".roboxhead";
	private static final String NEW_EXTENSION = ".rbxprinthead";
	private static final String INDEX_FILE_NAME = "index.json";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private LegacyHeadMigrator()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: LegacyHeadMigrator <sourceDir> <outputDir>");
			System.exit(1);
			return;
		}

		Path sourceDir = Path.of(args[0]);
		Path outputDir = Path.of(args[1]);
		int count = migrate(sourceDir, outputDir);
		System.out.println("Migrated " + count + " legacy print head(s) from " + sourceDir + " to " + outputDir);
	}

	/**
	 * @param sourceDir directory containing {@code *.roboxhead} files (scanned non-recursively)
	 * @param outputDir directory to write {@code <id>.rbxprinthead} files and {@code index.json} into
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
				try
				{
					RbxPrintHead head = LegacyRoboxHeadReader.read(legacyFile);
					String fileName = head.getId() + NEW_EXTENSION;
					RbxPrintHeadCodec.write(head, outputDir.resolve(fileName));
					emittedFileNames.add(fileName);
				}
				catch (IOException | RuntimeException e)
				{
					LOGGER.warn("Skipping malformed legacy print head: {}", legacyFile, e);
				}
			}
		}

		Collections.sort(emittedFileNames);
		INDEX_MAPPER.writeValue(outputDir.resolve(INDEX_FILE_NAME).toFile(), emittedFileNames);

		return emittedFileNames.size();
	}
}
