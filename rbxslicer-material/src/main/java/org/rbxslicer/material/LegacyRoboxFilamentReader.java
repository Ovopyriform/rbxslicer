package org.rbxslicer.material;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Reads the legacy AutoMaker {@code .roboxfilament} format — a Java {@link Properties} file,
 * ISO-8859-1 encoded with {@code \\uXXXX} escapes — and maps it to an {@link RbxMaterial}.
 *
 * <p>Key set and semantics mirror legacy
 * {@code org.openautomaker.base.configuration.datafileaccessors.FilamentContainer}. Three keys
 * ({@code cost_gbp_per_kg}, {@code default_length_m}, {@code filled}) were introduced in later
 * legacy versions and are optional here, each with the same default the legacy loader used.
 */
public final class LegacyRoboxFilamentReader
{
	private static final String NAME = "name";
	private static final String MATERIAL = "material";
	private static final String REEL_ID = "reelID";
	private static final String BRAND = "brand";
	private static final String CATEGORY = "category";
	private static final String DIAMETER = "diameter_mm";
	private static final String FILAMENT_MULTIPLIER = "filament_multiplier";
	private static final String FEED_RATE_MULTIPLIER = "feed_rate_multiplier";
	private static final String AMBIENT_TEMPERATURE_C = "ambient_temperature_C";
	private static final String FIRST_LAYER_BED_TEMPERATURE_C = "first_layer_bed_temperature_C";
	private static final String BED_TEMPERATURE_C = "bed_temperature_C";
	private static final String FIRST_LAYER_NOZZLE_TEMPERATURE_C = "first_layer_nozzle_temperature_C";
	private static final String NOZZLE_TEMPERATURE_C = "nozzle_temperature_C";
	private static final String DISPLAY_COLOUR = "display_colour";
	private static final String COST_GBP_PER_KG = "cost_gbp_per_kg";
	private static final String DEFAULT_LENGTH_M = "default_length_m";
	private static final String FILLED = "filled";

	private static final String DEFAULT_COST_GBP_PER_KG = "40";
	private static final String DEFAULT_LENGTH_M_VALUE = "240";
	private static final String DEFAULT_FILLED = "no";

	private LegacyRoboxFilamentReader()
	{
	}

	/**
	 * Read a single legacy {@code .roboxfilament} file.
	 *
	 * @param path path to the {@code .roboxfilament} file
	 * @return the parsed {@link RbxMaterial}
	 * @throws IOException if the file cannot be read or a required key is missing/malformed
	 */
	public static RbxMaterial read(Path path) throws IOException
	{
		try (InputStream in = Files.newInputStream(path))
		{
			return read(in);
		}
	}

	/**
	 * Read a legacy {@code .roboxfilament} stream.
	 *
	 * @param in the file contents
	 * @return the parsed {@link RbxMaterial}
	 * @throws IOException if the stream cannot be read or a required key is missing/malformed
	 */
	public static RbxMaterial read(InputStream in) throws IOException
	{
		Properties props = new Properties();
		props.load(in);

		String name = requireProperty(props, NAME);
		MaterialType material = MaterialType.fromCode(requireProperty(props, MATERIAL));
		String reelId = requireProperty(props, REEL_ID);
		String brand = props.getProperty(BRAND, "").trim();
		String category = props.getProperty(CATEGORY, "").trim();

		float diameterMm;
		float filamentMultiplier;
		float feedRateMultiplier;
		int ambientTemperatureC;
		int firstLayerBedTemperatureC;
		int bedTemperatureC;
		int firstLayerNozzleTemperatureC;
		int nozzleTemperatureC;
		float costGbpPerKg;
		int defaultLengthM;
		try
		{
			diameterMm = Float.parseFloat(requireProperty(props, DIAMETER));
			filamentMultiplier = Float.parseFloat(requireProperty(props, FILAMENT_MULTIPLIER));
			feedRateMultiplier = Float.parseFloat(requireProperty(props, FEED_RATE_MULTIPLIER));
			ambientTemperatureC = Integer.parseInt(requireProperty(props, AMBIENT_TEMPERATURE_C));
			firstLayerBedTemperatureC = Integer.parseInt(requireProperty(props, FIRST_LAYER_BED_TEMPERATURE_C));
			bedTemperatureC = Integer.parseInt(requireProperty(props, BED_TEMPERATURE_C));
			firstLayerNozzleTemperatureC = Integer.parseInt(requireProperty(props, FIRST_LAYER_NOZZLE_TEMPERATURE_C));
			nozzleTemperatureC = Integer.parseInt(requireProperty(props, NOZZLE_TEMPERATURE_C));
			costGbpPerKg = Float.parseFloat(props.getProperty(COST_GBP_PER_KG, DEFAULT_COST_GBP_PER_KG).trim());
			defaultLengthM = Integer.parseInt(props.getProperty(DEFAULT_LENGTH_M, DEFAULT_LENGTH_M_VALUE).trim());
		}
		catch (NumberFormatException e)
		{
			throw new IOException("Malformed numeric value in .roboxfilament file: " + e.getMessage(), e);
		}

		String displayColourHex = stripHash(requireProperty(props, DISPLAY_COLOUR));
		boolean filled = props.getProperty(FILLED, DEFAULT_FILLED).trim().equalsIgnoreCase("yes");

		return new RbxMaterial(reelId, name, material, brand, category, diameterMm,
				filamentMultiplier, feedRateMultiplier, ambientTemperatureC,
				firstLayerBedTemperatureC, bedTemperatureC, firstLayerNozzleTemperatureC,
				nozzleTemperatureC, displayColourHex, costGbpPerKg, defaultLengthM, filled);
	}

	private static String requireProperty(Properties props, String key) throws IOException
	{
		String value = props.getProperty(key);
		if (value == null)
			throw new IOException("Missing required key '" + key + "' in .roboxfilament file");

		return value.trim();
	}

	private static String stripHash(String colour)
	{
		return colour.startsWith("#") ? colour.substring(1) : colour;
	}
}
