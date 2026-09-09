package org.rbxslicer.macro;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.inject.Singleton;

/**
 * Loads the bundled GCode macro set (classpath resources under {@code /macros}, copied from the
 * legacy {@code .gcode} macro catalog with filenames normalised — see
 * {@code BundledMacroMigrator}).
 *
 * <p>Read-only — there is no user-override layer, matching {@code PrinterDefinitionLibrary}, not
 * the material/print-head libraries' shadow-and-restore pattern. The bundled set is loaded once
 * at construction and never changes.
 *
 * <p>Thread-safe: all state is built once in the constructor and never mutated afterwards.
 */
@Singleton
public final class MacroLibrary
{
	private static final String BUNDLED_INDEX = "/macros/index.json";
	private static final String BUNDLED_MACROS_PATH = "/macros/";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	private final List<MacroVariant> variants;
	private final Map<String, List<String>> bodiesByResourcePath;

	public MacroLibrary()
	{
		Map<String, List<String>> bodies = new LinkedHashMap<>();
		List<MacroVariant> loaded = new ArrayList<>();

		for (String resourcePath : loadIndex())
		{
			List<String> lines = loadBody(resourcePath);

			loaded.add(MacroVariant.parse(resourcePath));
			bodies.put(resourcePath, lines);
		}

		this.variants = List.copyOf(loaded);
		this.bodiesByResourcePath = Collections.unmodifiableMap(bodies);
	}

	/**
	 * Test-only: builds a library directly from resource-path-to-body-lines pairs, bypassing
	 * classpath loading — used to construct scenarios the real bundled set can't (and shouldn't)
	 * contain, such as a circular {@code Macro:} reference for {@link MacroExpander} tests.
	 */
	MacroLibrary(Map<String, List<String>> bodiesByResourcePath)
	{
		this.bodiesByResourcePath = Map.copyOf(bodiesByResourcePath);
		this.variants = bodiesByResourcePath.keySet().stream().map(MacroVariant::parse).toList();
	}

	/** Every bundled macro variant. */
	public List<MacroVariant> getAll()
	{
		return variants;
	}

	/**
	 * @param resourcePath a {@link MacroVariant#resourcePath()} from this library
	 * @return the file's lines, in order, with no trailing newlines
	 */
	List<String> getBody(String resourcePath)
	{
		List<String> lines = bodiesByResourcePath.get(resourcePath);
		if (lines == null)
			throw new MacroLoadException("No bundled macro body loaded for resource path: " + resourcePath);
		return lines;
	}

	/**
	 * These are compiled-in classpath resources — a missing or unreadable index is a packaging
	 * regression, not a runtime condition to degrade gracefully from, so this fails fast rather
	 * than silently loading a partial (or empty) library.
	 */
	private List<String> loadIndex()
	{
		try (InputStream indexStream = MacroLibrary.class.getResourceAsStream(BUNDLED_INDEX))
		{
			if (indexStream == null)
				throw new MacroLoadException("Bundled macro index not found on classpath: " + BUNDLED_INDEX);
			return INDEX_MAPPER.readValue(indexStream, INDEX_MAPPER.getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}
		catch (IOException e)
		{
			throw new MacroLoadException("Failed to read bundled macro index: " + BUNDLED_INDEX + ": " + e.getMessage());
		}
	}

	/** See {@link #loadIndex()} — same fail-fast rationale. */
	private List<String> loadBody(String resourcePath)
	{
		String resource = BUNDLED_MACROS_PATH + resourcePath;
		try (InputStream in = MacroLibrary.class.getResourceAsStream(resource))
		{
			if (in == null)
				throw new MacroLoadException("Bundled macro resource not found: " + resource);

			List<String> lines = new ArrayList<>();
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)))
			{
				String line;
				while ((line = reader.readLine()) != null)
					lines.add(line);
			}
			return lines;
		}
		catch (IOException e)
		{
			throw new MacroLoadException("Failed to load bundled macro: " + resource + ": " + e.getMessage());
		}
	}
}
