package org.rbxslicer.macro.migrate;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * One-time tool that converts the legacy {@code .gcode} macro catalog
 * (as shipped in {@code openautomaker-test-environment/src/main/resources/common/openautomaker/macros})
 * into this module's bundled resource set: filenames canonicalised (base name lowercase,
 * qualifier tokens uppercase, brackets stripped), {@code Macro:} directive lines in every body
 * rewritten to match, and a sorted {@code index.json} emitted alongside.
 *
 * <p><b>Its output is committed and is not regenerated at build or run time.</b> Re-run and
 * commit the result if the legacy catalog changes; don't hand-edit the emitted files except to
 * fix a one-off data bug.
 *
 * <p>Always writes to a fresh output directory, never in place — the default macOS filesystem is
 * case-insensitive, so a pure case rename is invisible to a plain move and would silently no-op.
 */
public final class BundledMacroMigrator
{
	private static final String EXTENSION = ".gcode";
	private static final String DIRECTIVE_PREFIX = "Macro:";
	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	// Ten legacy files (all "eject_stuck_material" variants) carry a Windows-1252 curly-quote
	// comment ("...create a small 'neck'...") and are not valid UTF-8. Windows-1252 is a superset
	// of ASCII, so decoding every source file with it is safe for the other 115 plain-ASCII files
	// too. Output is re-encoded as UTF-8, matching every other .rbx* format in this reactor.
	private static final Charset SOURCE_CHARSET = Charset.forName("windows-1252");

	private BundledMacroMigrator()
	{
	}

	public static void main(String[] args) throws IOException
	{
		if (args.length != 2)
		{
			System.err.println("Usage: BundledMacroMigrator <sourceDir> <outputDir>");
			System.exit(1);
			return;
		}

		int count = migrate(Path.of(args[0]), Path.of(args[1]));
		System.out.println("Migrated " + count + " macro files.");
	}

	public static int migrate(Path sourceDir, Path outputDir) throws IOException
	{
		Files.createDirectories(outputDir);

		List<Path> sourceFiles = listGCodeFiles(sourceDir);

		// canonical name -> source path, built first so directive rewriting can validate every
		// reference resolves to an emitted file
		Map<String, Path> canonicalToSource = new LinkedHashMap<>();
		for (Path source : sourceFiles)
		{
			String canonical = canonicalRelativePath(sourceDir, source);
			Path clash = canonicalToSource.putIfAbsent(canonical, source);
			if (clash != null)
				throw new IllegalStateException("Canonicalisation collision: '" + source + "' and '" + clash
						+ "' both map to '" + canonical + "'");
		}

		// canonical base name (directory-qualified) -> canonical relative path, for directive
		// rewriting. Legacy Macro: directives never cross printer-type subdirectories.
		Map<String, String> baseNameToCanonical = new LinkedHashMap<>();
		for (Map.Entry<String, Path> entry : canonicalToSource.entrySet())
		{
			String canonical = entry.getKey();
			String dir = canonical.contains("/") ? canonical.substring(0, canonical.indexOf('/') + 1) : "";
			String withoutExt = canonical.substring(dir.length(), canonical.length() - EXTENSION.length());
			baseNameToCanonical.putIfAbsent(dir + withoutExt.split("#")[0], canonical);
		}

		for (Map.Entry<String, Path> entry : canonicalToSource.entrySet())
		{
			String canonical = entry.getKey();
			Path source = entry.getValue();
			String dir = canonical.contains("/") ? canonical.substring(0, canonical.indexOf('/') + 1) : "";

			List<String> rewritten = new ArrayList<>();
			for (String line : Files.readAllLines(source, SOURCE_CHARSET))
			{
				String trimmed = line.trim();
				if (trimmed.startsWith(DIRECTIVE_PREFIX))
					rewritten.add(rewriteDirective(line, dir, baseNameToCanonical));
				else
					rewritten.add(line);
			}

			Path target = outputDir.resolve(canonical);
			Files.createDirectories(target.getParent());
			Files.write(target, rewritten, StandardCharsets.UTF_8);
		}

		List<String> index = new TreeMap<>(canonicalToSource).keySet().stream().toList();
		INDEX_MAPPER.writerWithDefaultPrettyPrinter().writeValue(outputDir.resolve("index.json").toFile(), index);

		return canonicalToSource.size();
	}

	private static List<Path> listGCodeFiles(Path sourceDir) throws IOException
	{
		try (Stream<Path> walk = Files.walk(sourceDir))
		{
			return walk.filter(Files::isRegularFile)
					.filter(p -> p.getFileName().toString().endsWith(EXTENSION))
					.toList();
		}
	}

	/** Canonicalises a source file's path, relative to {@code sourceDir}, to the bundled grammar. */
	private static String canonicalRelativePath(Path sourceDir, Path source)
	{
		Path relative = sourceDir.relativize(source);
		String printerTypeCode = relative.getNameCount() == 2 ? relative.getName(0).toString() : null;
		String filename = relative.getFileName().toString();

		String withoutExt = filename.substring(0, filename.length() - EXTENSION.length());
		String[] parts = withoutExt.split("#");

		StringBuilder canonical = new StringBuilder();
		canonical.append(canonicalBaseName(parts[0]));
		for (int i = 1; i < parts.length; i++)
			canonical.append('#').append(parts[i].toUpperCase(Locale.ROOT));
		canonical.append(EXTENSION);

		return printerTypeCode != null ? printerTypeCode + "/" + canonical : canonical.toString();
	}

	/** Lowercases and strips {@code (}/{@code )} — the only bracket-bearing name is {@code Level_Gantry_(2-points)}. */
	private static String canonicalBaseName(String baseName)
	{
		return baseName.replace("(", "").replace(")", "").toLowerCase(Locale.ROOT);
	}

	private static String rewriteDirective(String rawLine, String dir, Map<String, String> baseNameToCanonical)
	{
		int prefixIndex = rawLine.indexOf(DIRECTIVE_PREFIX);
		String before = rawLine.substring(0, prefixIndex);
		String target = rawLine.substring(prefixIndex + DIRECTIVE_PREFIX.length()).trim();

		String[] parts = target.split("#");
		String canonicalBase = canonicalBaseName(parts[0]);

		StringBuilder rewrittenTarget = new StringBuilder(canonicalBase);
		for (int i = 1; i < parts.length; i++)
			rewrittenTarget.append('#').append(parts[i].toUpperCase(Locale.ROOT));

		String lookupKey = dir + canonicalBase;
		if (!baseNameToCanonical.containsKey(lookupKey))
			throw new IllegalStateException("Macro: directive '" + target + "' in '" + rawLine
					+ "' does not resolve to any emitted file (looked for base name '" + lookupKey + "')");

		return before + DIRECTIVE_PREFIX + rewrittenTarget;
	}
}
