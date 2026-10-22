package org.rbxslicer.browser;

import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.material.MaterialCooling;
import org.rbxslicer.material.MaterialEntry;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

/**
 * The symmetric outbound/inbound JSON shapes for one material, and the guards a save must pass
 * before it reaches {@link org.rbxslicer.material.MaterialLibraryManager}.
 *
 * <p>The outbound shape ({@link #materialSummaryJson}/{@link #materialFieldsJson}) is <b>not</b>
 * symmetric with {@link RbxMaterial}: it flattens the {@code material} enum into three derived
 * fields ({@code materialCode}/{@code materialName}/{@code densityGcm3}) and omits {@code id}.
 * Rather than invert that flattening, an inbound save posts only the 19 fields a user can
 * actually edit in the detail dialog (14, plus the five part-cooling fields); {@link #applyPatch} merges
 * them onto the existing entry's material, carrying the enum and {@code costGbpPerKg} — neither
 * of which the dialog shows — straight through untouched. This keeps the reel-EEPROM-ordinal
 * {@link org.rbxslicer.material.MaterialType} enum and the cost figure out of the UI's hands
 * entirely, and it means {@code id} is only ever used as a lookup key, never written from the
 * request — a save can never orphan a file under a changed id or write outside the user
 * material directory.
 */
final class MaterialJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** `^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$` — real ids look like "RBX-PLA-A50001" or "U0123456789ABCDE". */
	private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

	private static final Pattern HEX_COLOUR = Pattern.compile("^[0-9A-Fa-f]{6}$");

	private MaterialJson() {}

	/**
	 * Flattens a {@link MaterialEntry} into the JSON shape the UI's material list/detail dialog
	 * consumes. {@code favourite} is passed in rather than read off {@code entry} — a
	 * {@link MaterialEntry} has no back-reference to the owning
	 * {@link org.rbxslicer.material.MaterialLibraryManager}, so it could only ever report
	 * {@code false} (see {@code rbxslicer-material/CLAUDE.md}'s "Favourites" section).
	 */
	static ObjectNode materialSummaryJson(MaterialEntry entry, boolean favourite)
	{
		ObjectNode json = materialFieldsJson(entry.getMaterial())
			.put("id", entry.getMaterial().getId())
			.put("origin", entry.getOrigin().name())
			.put("mutable", entry.isMutable())
			.put("deletable", entry.isDeletable())
			.put("resettable", entry.isResettable())
			.put("favourite", favourite);

		// The bundled default this entry shadows, so the detail dialog can flag which fields
		// were changed by the override (Rule B-5 — Java marshals it, the UI does the diffing).
		if (entry.getOriginalMaterial() != null)
			json.set("original", materialFieldsJson(entry.getOriginalMaterial()));

		return json;
	}

	/**
	 * The value fields shared by a material and, for an overridden entry, the default it shadows.
	 * Deliberately carries no {@code favourite} field: the shadowed default (the {@code original}
	 * block of an {@code OVERRIDDEN} {@link #materialSummaryJson}) has no independent favourite
	 * state — a material id is global across DEFAULT/OVERRIDDEN/USER, so there is only ever one
	 * favourite flag per id, not one per shadowed layer.
	 */
	static ObjectNode materialFieldsJson(RbxMaterial material)
	{
		return MAPPER.createObjectNode()
			.put("name", material.getName())
			.put("materialCode", material.getMaterial().name())
			.put("materialName", material.getMaterial().getFriendlyName())
			.put("densityGcm3", material.getMaterial().getDensity())
			.put("brand", material.getBrand())
			.put("category", material.getCategory())
			.put("diameterMm", material.getDiameterMm())
			.put("filamentMultiplier", material.getFilamentMultiplier())
			.put("feedRateMultiplier", material.getFeedRateMultiplier())
			.put("ambientTemperatureC", material.getAmbientTemperatureC())
			.put("firstLayerBedTemperatureC", material.getFirstLayerBedTemperatureC())
			.put("bedTemperatureC", material.getBedTemperatureC())
			.put("firstLayerNozzleTemperatureC", material.getFirstLayerNozzleTemperatureC())
			.put("nozzleTemperatureC", material.getNozzleTemperatureC())
			.put("displayColourHex", material.getDisplayColourHex())
			.put("costGbpPerKg", material.getCostGbpPerKg())
			.put("defaultLengthM", material.getDefaultLengthM())
			.put("filled", material.isFilled())
			.setAll(coolingJson(material.getCooling()));
	}

	/**
	 * The five part-cooling fields as <em>effective</em> values (the material's own override, else its
	 * {@link MaterialType} default) — the UI never sees whether a value is inherited; it compares with
	 * {@link #materialTypeJson}'s {@code cooling} block to show a "default" hint.
	 */
	private static ObjectNode coolingJson(MaterialCooling cooling)
	{
		return MAPPER.createObjectNode()
			.put("fanEnabled", cooling.fanEnabled())
			.put("fanSpeedMinPct", cooling.fanSpeedMinPct())
			.put("fanSpeedMaxPct", cooling.fanSpeedMaxPct())
			.put("bridgeFanSpeedPct", cooling.bridgeFanSpeedPct())
			.put("fanFullLayer", cooling.fanFullLayer());
	}

	/**
	 * Merges {@code patch}'s editable fields onto {@code base}, preserving {@code base}'s id,
	 * material type, and cost verbatim — those three never cross the wire inbound. A key absent
	 * from {@code patch} keeps {@code base}'s value, so a partial patch is always well-formed.
	 *
	 * <p>A cooling value equal to the material type's default is stored as "inherit" (null), not as
	 * an override, so the material keeps following the type if its default is ever tuned.
	 */
	static RbxMaterial applyPatch(RbxMaterial base, JsonNode patch)
	{
		return new RbxMaterial(
			base.getId(),
			patch.path("name").asText(base.getName()),
			base.getMaterial(),
			patch.path("brand").asText(base.getBrand()),
			patch.path("category").asText(base.getCategory()),
			(float) patch.path("diameterMm").asDouble(base.getDiameterMm()),
			(float) patch.path("filamentMultiplier").asDouble(base.getFilamentMultiplier()),
			(float) patch.path("feedRateMultiplier").asDouble(base.getFeedRateMultiplier()),
			patch.path("ambientTemperatureC").asInt(base.getAmbientTemperatureC()),
			patch.path("firstLayerBedTemperatureC").asInt(base.getFirstLayerBedTemperatureC()),
			patch.path("bedTemperatureC").asInt(base.getBedTemperatureC()),
			patch.path("firstLayerNozzleTemperatureC").asInt(base.getFirstLayerNozzleTemperatureC()),
			patch.path("nozzleTemperatureC").asInt(base.getNozzleTemperatureC()),
			patch.path("displayColourHex").asText(base.getDisplayColourHex()).toUpperCase(java.util.Locale.ROOT),
			base.getCostGbpPerKg(),
			patch.path("defaultLengthM").asInt(base.getDefaultLengthM()),
			patch.path("filled").asBoolean(base.isFilled()),
			coolingOverride(patch, "fanEnabled", base.getFanEnabledOverride(),
				base.getMaterial().getDefaultCooling().fanEnabled(), JsonNode::asBoolean),
			coolingOverride(patch, "fanSpeedMinPct", base.getFanSpeedMinPctOverride(),
				base.getMaterial().getDefaultCooling().fanSpeedMinPct(), JsonNode::asInt),
			coolingOverride(patch, "fanSpeedMaxPct", base.getFanSpeedMaxPctOverride(),
				base.getMaterial().getDefaultCooling().fanSpeedMaxPct(), JsonNode::asInt),
			coolingOverride(patch, "bridgeFanSpeedPct", base.getBridgeFanSpeedPctOverride(),
				base.getMaterial().getDefaultCooling().bridgeFanSpeedPct(), JsonNode::asInt),
			coolingOverride(patch, "fanFullLayer", base.getFanFullLayerOverride(),
				base.getMaterial().getDefaultCooling().fanFullLayer(), JsonNode::asInt));
	}

	/**
	 * One cooling field of a patch: absent keeps {@code current} (the base's own override, possibly
	 * null), a value equal to the type default becomes null (inherit), anything else is an override.
	 */
	private static <T> T coolingOverride(JsonNode patch, String key, T current, T typeDefault,
			java.util.function.Function<JsonNode, T> read)
	{
		JsonNode node = patch.path(key);
		if (node.isMissingNode() || node.isNull())
			return current;

		T value = read.apply(node);
		return value.equals(typeDefault) ? null : value;
	}

	/** One {@link MaterialType} flattened to the {@code {code, name}} shape the detail dialog's
	 *  create-mode Material picker consumes. */
	static ObjectNode materialTypeJson(MaterialType type)
	{
		ObjectNode json = MAPPER.createObjectNode()
			.put("code", type.name())
			.put("name", type.getFriendlyName());
		json.set("cooling", coolingJson(type.getDefaultCooling()));
		return json;
	}

	/**
	 * Resolves {@code code} to a {@link MaterialType}, rejecting anything that isn't one of the
	 * enum's own constant names. Deliberately stricter than {@link MaterialType#fromCode}'s
	 * legacy fall-back-to-{@code SPC} behaviour (used when decoding a reel EEPROM, where an
	 * unrecognised code is the printer's data, not a live user choice) — here {@code code} always
	 * comes from the detail dialog's create-mode Material picker, itself populated via
	 * {@link #materialTypeJson}, so an unrecognised value means something is wrong and should fail
	 * loudly rather than silently becoming "Special".
	 *
	 * @throws IllegalArgumentException if {@code code} isn't a real {@link MaterialType} name
	 */
	static MaterialType requireMaterialCode(String code)
	{
		if (code != null)
		{
			try
			{
				return MaterialType.valueOf(code);
			}
			catch (IllegalArgumentException ignored)
			{
				// fall through to the exception below
			}
		}
		throw new IllegalArgumentException("Unknown material type: " + code);
	}

	/**
	 * Rejects an id that isn't a plausible material id shape, before it is ever used to build a
	 * filesystem path. This is a defence-in-depth check — the load-bearing guard is that
	 * {@code saveMaterial}/{@code deleteMaterial} only ever act on an id already present in
	 * {@link org.rbxslicer.material.MaterialLibraryManager#findEntryById}, which a traversal
	 * string can never be.
	 *
	 * @throws IllegalArgumentException if {@code id} doesn't match the expected shape
	 */
	static void requireSafeId(String id)
	{
		if (id == null || !SAFE_ID.matcher(id).matches())
			throw new IllegalArgumentException("Invalid material id");
	}

	/**
	 * Validates a merged material before it is written to disk. Java is the trust boundary here
	 * — the UI's detail dialog clamps diameter/nozzle/bed/ambient temperature to tighter,
	 * printer-appropriate ranges on input (see {@code BOUNDS} in {@code material-detail-dialog.js}),
	 * but this method's own (looser) ranges are what a save is actually checked against, and a
	 * rejected save must still be possible; every message here is shown to the user verbatim (the
	 * bridge discards failure codes).
	 *
	 * @throws IllegalArgumentException with a user-presentable message if a value is out of range
	 */
	static void validate(RbxMaterial material)
	{
		require(material.getName() != null && !material.getName().isBlank(), "Name must not be empty");
		require(material.getDisplayColourHex() != null && HEX_COLOUR.matcher(material.getDisplayColourHex()).matches(),
			"Colour must be a 6-digit hex value");
		require(finite(material.getDiameterMm()) && material.getDiameterMm() > 0 && material.getDiameterMm() <= 10,
			"Diameter must be between 0 and 10 mm");
		require(inTempRange(material.getAmbientTemperatureC()), "Ambient temperature must be between 0 and 500°C");
		require(inTempRange(material.getFirstLayerBedTemperatureC()), "First layer bed temperature must be between 0 and 500°C");
		require(inTempRange(material.getBedTemperatureC()), "Bed temperature must be between 0 and 500°C");
		require(inTempRange(material.getFirstLayerNozzleTemperatureC()), "First layer nozzle temperature must be between 0 and 500°C");
		require(inTempRange(material.getNozzleTemperatureC()), "Nozzle temperature must be between 0 and 500°C");
		require(finite(material.getFilamentMultiplier()) && inMultiplierRange(material.getFilamentMultiplier()),
			"Extrusion trim must be between 0.1 and 5.0");
		require(finite(material.getFeedRateMultiplier()) && inMultiplierRange(material.getFeedRateMultiplier()),
			"Print speed trim must be between 0.1 and 5.0");
		require(material.getDefaultLengthM() >= 0 && material.getDefaultLengthM() <= 100_000,
			"Length must be between 0 and 100000 m");

		MaterialCooling cooling = material.getCooling();
		require(inPercentRange(cooling.fanSpeedMinPct()), "Minimum fan speed must be between 0 and 100%");
		require(inPercentRange(cooling.fanSpeedMaxPct()), "Maximum fan speed must be between 0 and 100%");
		require(inPercentRange(cooling.bridgeFanSpeedPct()), "Bridge fan speed must be between 0 and 100%");
		require(cooling.fanSpeedMinPct() <= cooling.fanSpeedMaxPct(),
			"Minimum fan speed must not exceed the maximum (" + cooling.fanSpeedMinPct() + "% vs " + cooling.fanSpeedMaxPct() + "%)");
		require(cooling.fanFullLayer() >= 0 && cooling.fanFullLayer() <= 100, "Full-speed layer must be between 0 and 100");
	}

	private static boolean inPercentRange(int pct)
	{
		return pct >= 0 && pct <= 100;
	}

	private static boolean inTempRange(int c)
	{
		return c >= 0 && c <= 500;
	}

	private static boolean inMultiplierRange(float m)
	{
		return m >= 0.1f && m <= 5.0f;
	}

	private static boolean finite(float f)
	{
		return !Float.isNaN(f) && !Float.isInfinite(f);
	}

	private static void require(boolean condition, String message)
	{
		if (!condition)
			throw new IllegalArgumentException(message);
	}
}
