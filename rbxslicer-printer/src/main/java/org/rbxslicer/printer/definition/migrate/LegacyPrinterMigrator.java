package org.rbxslicer.printer.definition.migrate;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.rbxslicer.printer.definition.LegacyRoboxPrinterReader;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.definition.RbxPrinterCodec;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

/**
 * One-time migration tool: converts every legacy {@code .roboxprinter} file in a source
 * directory to {@code .rbxprinter} JSON in an output directory, plus an {@code index.json}
 * listing the emitted file names (classpath resources inside a jar can't be directory-listed,
 * so {@link org.rbxslicer.printer.definition.PrinterDefinitionLibrary} reads this index to find
 * them).
 *
 * <p>Run once to (re-)generate the bundled default set under
 * {@code src/main/resources/printerdefinitions}; the output is committed to source control, not
 * generated at build or run time.
 *
 * <p>Usage: {@code java ... LegacyPrinterMigrator <sourceDir> <outputDir>}
 */
public final class LegacyPrinterMigrator
{
	private static final String LEGACY_EXTENSION = ".roboxprinter";
	private static final String NEW_EXTENSION = ".rbxprinter";
	private static final String INDEX_FILE_NAME = "index.json";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper()
			.enable(SerializationFeature.INDENT_OUTPUT);

	private LegacyPrinterMigrator()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: LegacyPrinterMigrator <sourceDir> <outputDir>");
			System.exit(1);
			return;
		}

		Path sourceDir = Path.of(args[0]);
		Path outputDir = Path.of(args[1]);
		int count = migrate(sourceDir, outputDir);
		System.out.println("Migrated " + count + " legacy printer definition(s) from " + sourceDir + " to " + outputDir);
	}

	/**
	 * @param sourceDir directory containing {@code *.roboxprinter} files (scanned non-recursively)
	 * @param outputDir directory to write {@code <id>.rbxprinter} files and {@code index.json} into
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
				RbxPrinter printer = LegacyRoboxPrinterReader.read(legacyFile);
				String fileName = printer.getId() + NEW_EXTENSION;
				RbxPrinterCodec.write(printer, outputDir.resolve(fileName));
				emittedFileNames.add(fileName);
			}
		}

		Collections.sort(emittedFileNames);
		INDEX_MAPPER.writeValue(outputDir.resolve(INDEX_FILE_NAME).toFile(), emittedFileNames);

		return emittedFileNames.size();
	}
}
