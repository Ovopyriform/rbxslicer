package org.rbxslicer.printhead;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Reads the legacy AutoMaker {@code .roboxhead} format — already JSON, but with unit-less nozzle
 * field names and no {@code id}/{@code name} of its own — and maps it to an {@link RbxPrintHead}.
 *
 * <p>Key set and semantics mirror legacy
 * {@code org.openautomaker.base.configuration.fileRepresentation.HeadFile}. The legacy format has
 * no {@code id} or {@code name} field: {@code typeCode} (e.g. {@code "RBX01-SM"}) becomes the id,
 * and the caller-supplied name (conventionally the source file's base name, e.g.
 * {@code "Single Material 0.3mm 0.8mm"}) becomes the name.
 */
public final class LegacyRoboxHeadReader
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private LegacyRoboxHeadReader()
	{
	}

	/**
	 * Read a single legacy {@code .roboxhead} file, using its file name (minus extension) as the
	 * resulting print head's name.
	 *
	 * @param path path to the {@code .roboxhead} file
	 * @return the parsed {@link RbxPrintHead}
	 * @throws IOException if the file cannot be read or parsed
	 */
	public static RbxPrintHead read(Path path) throws IOException
	{
		String fileName = path.getFileName().toString();
		int dot = fileName.lastIndexOf('.');
		String name = dot > 0 ? fileName.substring(0, dot) : fileName;

		try (InputStream in = Files.newInputStream(path))
		{
			return read(in, name);
		}
	}

	/**
	 * Read a legacy {@code .roboxhead} stream.
	 *
	 * @param in   the file contents
	 * @param name the name to give the resulting print head (the legacy format has none of its own)
	 * @return the parsed {@link RbxPrintHead}
	 * @throws IOException if the stream cannot be read or parsed
	 */
	public static RbxPrintHead read(InputStream in, String name) throws IOException
	{
		LegacyHeadJson legacy = MAPPER.readValue(in, LegacyHeadJson.class);

		List<NozzleHeater> nozzleHeaters = legacy.nozzleHeaters.stream()
				.map(h -> new NozzleHeater(h.maximum_temperature_C, h.beta, h.tcal))
				.toList();

		List<Nozzle> nozzles = legacy.nozzles.stream()
				.map(n -> new Nozzle(n.diameter,
						n.defaultXOffset, n.minXOffset, n.maxXOffset,
						n.defaultYOffset, n.minYOffset, n.maxYOffset,
						n.defaultZOffset, n.minZOffset, n.maxZOffset,
						n.defaultBOffset, n.minBOffset, n.maxBOffset,
						n.defaultExtrusionWidth, n.minExtrusionWidth, n.maxExtrusionWidth,
						n.associatedExtruder))
				.toList();

		return new RbxPrintHead(legacy.typeCode, name, null, legacy.type, legacy.valves, false,
				legacy.zReduction, nozzleHeaters, nozzles);
	}

	/** Mirrors the on-disk shape of a legacy {@code .roboxhead} file, for parsing only. */
	private static final class LegacyHeadJson
	{
		final String typeCode;
		final HeadType type;
		final ValveType valves;
		final float zReduction;
		final List<LegacyNozzleHeaterJson> nozzleHeaters;
		final List<LegacyNozzleJson> nozzles;

		@JsonCreator
		LegacyHeadJson(
				@JsonProperty("version") int version,
				@JsonProperty("typeCode") String typeCode,
				@JsonProperty("type") HeadType type,
				@JsonProperty("valves") ValveType valves,
				@JsonProperty("zReduction") float zReduction,
				@JsonProperty("nozzleHeaters") List<LegacyNozzleHeaterJson> nozzleHeaters,
				@JsonProperty("nozzles") List<LegacyNozzleJson> nozzles)
		{
			this.typeCode = typeCode;
			this.type = type;
			this.valves = valves;
			this.zReduction = zReduction;
			this.nozzleHeaters = nozzleHeaters;
			this.nozzles = nozzles;
		}
	}

	private static final class LegacyNozzleHeaterJson
	{
		final int maximum_temperature_C;
		final float beta;
		final float tcal;

		@JsonCreator
		LegacyNozzleHeaterJson(
				@JsonProperty("maximum_temperature_C") int maximum_temperature_C,
				@JsonProperty("beta") float beta,
				@JsonProperty("tcal") float tcal)
		{
			this.maximum_temperature_C = maximum_temperature_C;
			this.beta = beta;
			this.tcal = tcal;
		}
	}

	private static final class LegacyNozzleJson
	{
		final float diameter;
		final float defaultXOffset;
		final float minXOffset;
		final float maxXOffset;
		final float defaultYOffset;
		final float minYOffset;
		final float maxYOffset;
		final float defaultZOffset;
		final float minZOffset;
		final float maxZOffset;
		final float defaultBOffset;
		final float minBOffset;
		final float maxBOffset;
		final float defaultExtrusionWidth;
		final float minExtrusionWidth;
		final float maxExtrusionWidth;
		final String associatedExtruder;

		@JsonCreator
		LegacyNozzleJson(
				@JsonProperty("diameter") float diameter,
				@JsonProperty("defaultXOffset") float defaultXOffset,
				@JsonProperty("minXOffset") float minXOffset,
				@JsonProperty("maxXOffset") float maxXOffset,
				@JsonProperty("defaultYOffset") float defaultYOffset,
				@JsonProperty("minYOffset") float minYOffset,
				@JsonProperty("maxYOffset") float maxYOffset,
				@JsonProperty("defaultZOffset") float defaultZOffset,
				@JsonProperty("minZOffset") float minZOffset,
				@JsonProperty("maxZOffset") float maxZOffset,
				@JsonProperty("defaultBOffset") float defaultBOffset,
				@JsonProperty("minBOffset") float minBOffset,
				@JsonProperty("maxBOffset") float maxBOffset,
				@JsonProperty("defaultExtrusionWidth") float defaultExtrusionWidth,
				@JsonProperty("minExtrusionWidth") float minExtrusionWidth,
				@JsonProperty("maxExtrusionWidth") float maxExtrusionWidth,
				@JsonProperty("associatedExtruder") String associatedExtruder)
		{
			this.diameter = diameter;
			this.defaultXOffset = defaultXOffset;
			this.minXOffset = minXOffset;
			this.maxXOffset = maxXOffset;
			this.defaultYOffset = defaultYOffset;
			this.minYOffset = minYOffset;
			this.maxYOffset = maxYOffset;
			this.defaultZOffset = defaultZOffset;
			this.minZOffset = minZOffset;
			this.maxZOffset = maxZOffset;
			this.defaultBOffset = defaultBOffset;
			this.minBOffset = minBOffset;
			this.maxBOffset = maxBOffset;
			this.defaultExtrusionWidth = defaultExtrusionWidth;
			this.minExtrusionWidth = minExtrusionWidth;
			this.maxExtrusionWidth = maxExtrusionWidth;
			this.associatedExtruder = associatedExtruder;
		}
	}
}
