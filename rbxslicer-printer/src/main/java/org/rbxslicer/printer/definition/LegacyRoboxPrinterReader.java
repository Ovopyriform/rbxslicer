package org.rbxslicer.printer.definition;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reads the legacy AutoMaker {@code .roboxprinter} format — already JSON, but with unit-less
 * print-volume field names and an edition {@code friendlyName} — and maps it to an
 * {@link RbxPrinter}.
 *
 * <p>Key set and semantics mirror legacy
 * {@code org.openautomaker.base.configuration.fileRepresentation.PrinterDefinitionFile} (and
 * nested {@code PrinterEdition}). Unlike the legacy {@code .roboxhead} format, {@code typeCode}
 * and {@code friendlyName} are both present, so both {@link RbxPrinter#getId()} and
 * {@link RbxPrinter#getName()} come directly from the file — no filename fallback is needed.
 */
public final class LegacyRoboxPrinterReader
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private LegacyRoboxPrinterReader()
	{
	}

	/**
	 * Read a single legacy {@code .roboxprinter} file.
	 *
	 * @param path path to the {@code .roboxprinter} file
	 * @return the parsed {@link RbxPrinter}
	 * @throws IOException if the file cannot be read or parsed
	 */
	public static RbxPrinter read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	/**
	 * Read a legacy {@code .roboxprinter} stream.
	 *
	 * @param in the file contents
	 * @return the parsed {@link RbxPrinter}
	 * @throws IOException if the stream cannot be read or parsed
	 */
	public static RbxPrinter read(InputStream in) throws IOException
	{
		LegacyPrinterJson legacy = MAPPER.readValue(in, LegacyPrinterJson.class);

		List<RbxPrinterEdition> editions = legacy.editions.stream()
				.map(e -> new RbxPrinterEdition(e.typeCode, e.friendlyName))
				.toList();

		return new RbxPrinter(legacy.typeCode, legacy.friendlyName, editions,
				legacy.compatibleHeads,
				legacy.printVolumeWidth, legacy.printVolumeDepth, legacy.printVolumeHeight);
	}

	/** Mirrors the on-disk shape of a legacy {@code .roboxprinter} file, for parsing only. */
	private static final class LegacyPrinterJson
	{
		final String typeCode;
		final String friendlyName;
		final List<LegacyEditionJson> editions;
		final List<String> compatibleHeads;
		final int printVolumeWidth;
		final int printVolumeDepth;
		final int printVolumeHeight;

		@JsonCreator
		LegacyPrinterJson(
				@JsonProperty("version") int version,
				@JsonProperty("typeCode") String typeCode,
				@JsonProperty("friendlyName") String friendlyName,
				@JsonProperty("editions") List<LegacyEditionJson> editions,
				@JsonProperty("compatibleHeads") List<String> compatibleHeads,
				@JsonProperty("printVolumeWidth") int printVolumeWidth,
				@JsonProperty("printVolumeDepth") int printVolumeDepth,
				@JsonProperty("printVolumeHeight") int printVolumeHeight)
		{
			this.typeCode = typeCode;
			this.friendlyName = friendlyName;
			this.editions = editions;
			this.compatibleHeads = compatibleHeads;
			this.printVolumeWidth = printVolumeWidth;
			this.printVolumeDepth = printVolumeDepth;
			this.printVolumeHeight = printVolumeHeight;
		}
	}

	private static final class LegacyEditionJson
	{
		final String typeCode;
		final String friendlyName;

		@JsonCreator
		LegacyEditionJson(
				@JsonProperty("typeCode") String typeCode,
				@JsonProperty("friendlyName") String friendlyName)
		{
			this.typeCode = typeCode;
			this.friendlyName = friendlyName;
		}
	}
}
