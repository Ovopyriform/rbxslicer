package org.rbxslicer.printer.definition;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.inject.Singleton;

/**
 * Loads the bundled printer hardware definition set (classpath resources under
 * {@code /printerdefinitions}, migrated from the legacy {@code .roboxprinter} catalog).
 *
 * <p>Unlike the material and print head libraries, printer definitions are immutable — there is
 * no user-override layer. The bundled set is loaded once at construction and never changes.
 *
 * <p>Thread-safe: all state is built once in the constructor and never mutated afterwards.
 */
@Singleton
public class PrinterDefinitionLibrary
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final String BUNDLED_INDEX = "/printerdefinitions/index.json";
	private static final String BUNDLED_PRINTERDEF_PATH = "/printerdefinitions/";

	private static final ObjectMapper INDEX_MAPPER = new ObjectMapper();

	private final List<RbxPrinter> printers;
	private final Map<String, RbxPrinter> byId;

	public PrinterDefinitionLibrary()
	{
		this.printers = List.copyOf(loadBundledDefaults());

		// Case-insensitive: matches legacy PrinterType.getPrinterTypeForTypeCode, since the
		// model code's casing on the wire (USB EEPROM / Root printer ID) is not guaranteed to
		// match the bundled definition's id exactly.
		Map<String, RbxPrinter> map = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (RbxPrinter printer : printers)
			map.put(printer.getId(), printer);
		this.byId = Collections.unmodifiableMap(map);
	}

	/** All bundled printer hardware definitions. */
	public List<RbxPrinter> getAll()
	{
		return printers;
	}

	/**
	 * Look up the hardware definition for a printer model code (e.g. {@code "RBX01"}, matching
	 * {@code DiscoveredPrinter.getModel()}).
	 *
	 * @param modelCode the printer model code
	 * @return the matching definition, or empty if the model is unknown
	 */
	public Optional<RbxPrinter> findByModel(String modelCode)
	{
		return Optional.ofNullable(byId.get(modelCode));
	}

	private List<RbxPrinter> loadBundledDefaults()
	{
		List<String> fileNames;
		try (InputStream indexStream = PrinterDefinitionLibrary.class.getResourceAsStream(BUNDLED_INDEX))
		{
			if (indexStream == null)
			{
				LOGGER.warn("Bundled printer definition index not found on classpath: {}", BUNDLED_INDEX);
				return List.of();
			}
			fileNames = INDEX_MAPPER.readValue(indexStream, INDEX_MAPPER.getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}
		catch (IOException e)
		{
			LOGGER.warn("Failed to read bundled printer definition index: {}", BUNDLED_INDEX, e);
			return List.of();
		}

		List<RbxPrinter> result = new ArrayList<>(fileNames.size());
		for (String fileName : fileNames)
		{
			String resourcePath = BUNDLED_PRINTERDEF_PATH + fileName;
			try (InputStream in = PrinterDefinitionLibrary.class.getResourceAsStream(resourcePath))
			{
				if (in == null)
				{
					LOGGER.warn("Bundled printer definition resource not found: {}", resourcePath);
					continue;
				}
				result.add(RbxPrinterCodec.read(in));
			}
			catch (IOException e)
			{
				LOGGER.warn("Failed to load bundled printer definition: {}", resourcePath, e);
			}
		}
		return result;
	}
}
