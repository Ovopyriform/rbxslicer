package org.rbxslicer.browser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MaterialJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static RbxMaterial baseMaterial()
	{
		return new RbxMaterial("RBX-PLA-A50001", "Atomic Grey", MaterialType.PLA, "Robox", "Generic",
			1.75f, 1.0f, 1.0f, 25, 60, 55, 220, 215, "888780", 22.5f, 240, false);
	}

	// ── applyPatch ──────────────────────────────────────────────────────────

	@Test
	void applyPatchPreservesMaterialTypeAndCostWhenPatchOmitsThem()
	{
		RbxMaterial base = baseMaterial();
		ObjectNode patch = MAPPER.createObjectNode().put("name", "New name");

		RbxMaterial merged = MaterialJson.applyPatch(base, patch);

		assertThat(merged.getMaterial()).isEqualTo(base.getMaterial());
		assertThat(merged.getCostGbpPerKg()).isEqualTo(base.getCostGbpPerKg());
		assertThat(merged.getId()).isEqualTo(base.getId());
		assertThat(merged.getName()).isEqualTo("New name");
	}

	@Test
	void applyPatchAppliesEveryEditableKey()
	{
		RbxMaterial base = baseMaterial();
		ObjectNode patch = MAPPER.createObjectNode()
			.put("name", "Clear Blue")
			.put("brand", "Acme")
			.put("category", "HDGlass™")
			.put("diameterMm", 2.85)
			.put("filamentMultiplier", 1.05)
			.put("feedRateMultiplier", 0.95)
			.put("ambientTemperatureC", 22)
			.put("firstLayerBedTemperatureC", 65)
			.put("bedTemperatureC", 60)
			.put("firstLayerNozzleTemperatureC", 245)
			.put("nozzleTemperatureC", 240)
			.put("displayColourHex", "d85a30")
			.put("defaultLengthM", 330)
			.put("filled", true);

		RbxMaterial merged = MaterialJson.applyPatch(base, patch);

		assertThat(merged.getName()).isEqualTo("Clear Blue");
		assertThat(merged.getBrand()).isEqualTo("Acme");
		assertThat(merged.getCategory()).isEqualTo("HDGlass™");
		assertThat(merged.getDiameterMm()).isEqualTo(2.85f);
		assertThat(merged.getFilamentMultiplier()).isEqualTo(1.05f);
		assertThat(merged.getFeedRateMultiplier()).isEqualTo(0.95f);
		assertThat(merged.getAmbientTemperatureC()).isEqualTo(22);
		assertThat(merged.getFirstLayerBedTemperatureC()).isEqualTo(65);
		assertThat(merged.getBedTemperatureC()).isEqualTo(60);
		assertThat(merged.getFirstLayerNozzleTemperatureC()).isEqualTo(245);
		assertThat(merged.getNozzleTemperatureC()).isEqualTo(240);
		// applyPatch uppercases the colour on merge, regardless of the patch's own casing.
		assertThat(merged.getDisplayColourHex()).isEqualTo("D85A30");
		assertThat(merged.getDefaultLengthM()).isEqualTo(330);
		assertThat(merged.isFilled()).isTrue();
	}

	@Test
	void applyPatchWithEmptyPatchReturnsEquivalentMaterial()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial merged = MaterialJson.applyPatch(base, MAPPER.createObjectNode());

		assertThat(merged.getName()).isEqualTo(base.getName());
		assertThat(merged.getBrand()).isEqualTo(base.getBrand());
		assertThat(merged.getDisplayColourHex()).isEqualTo(base.getDisplayColourHex().toUpperCase());
	}

	// ── requireSafeId ───────────────────────────────────────────────────────

	@Test
	void requireSafeIdAcceptsRealIdShapes()
	{
		MaterialJson.requireSafeId("RBX-PLA-A50001");
		MaterialJson.requireSafeId("U0123456789ABCDE");
	}

	@Test
	void requireSafeIdRejectsTraversalAndMalformedIds()
	{
		assertThatThrownBy(() -> MaterialJson.requireSafeId("../evil"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireSafeId("a/b"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireSafeId(".."))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireSafeId(""))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireSafeId(null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireSafeId("a".repeat(65)))
			.isInstanceOf(IllegalArgumentException.class);
	}

	// ── requireMaterialCode ─────────────────────────────────────────────────

	@Test
	void requireMaterialCodeResolvesEveryEnumName()
	{
		for (MaterialType type : MaterialType.values())
			assertThat(MaterialJson.requireMaterialCode(type.name())).isEqualTo(type);
	}

	@Test
	void requireMaterialCodeRejectsUnknownCodeRatherThanFallingBackToSpc()
	{
		assertThatThrownBy(() -> MaterialJson.requireMaterialCode("NOPE"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> MaterialJson.requireMaterialCode(null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	// ── validate ────────────────────────────────────────────────────────────

	@Test
	void validateAcceptsAWellFormedMaterial()
	{
		MaterialJson.validate(baseMaterial());
	}

	@Test
	void validateRejectsBlankName()
	{
		RbxMaterial invalid = baseMaterial().copy("RBX-PLA-A50001", "  ");
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Name");
	}

	@Test
	void validateRejectsColourWithLeadingHash()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial invalid = MaterialJson.applyPatch(base,
			MAPPER.createObjectNode().put("displayColourHex", "#D85A30"));
		// applyPatch uppercases but does not strip a leading '#' — validate must still reject it.
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Colour");
	}

	@Test
	void validateRejectsNonHexColour()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial invalid = MaterialJson.applyPatch(base,
			MAPPER.createObjectNode().put("displayColourHex", "GGGGGG"));
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Colour");
	}

	@Test
	void validateRejectsZeroDiameter()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial invalid = MaterialJson.applyPatch(base,
			MAPPER.createObjectNode().put("diameterMm", 0));
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Diameter");
	}

	@Test
	void validateRejectsOutOfRangeTemperature()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial invalid = MaterialJson.applyPatch(base,
			MAPPER.createObjectNode().put("nozzleTemperatureC", 900));
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Nozzle temperature");
	}

	@Test
	void validateRejectsOutOfRangeMultiplier()
	{
		RbxMaterial base = baseMaterial();
		RbxMaterial invalid = MaterialJson.applyPatch(base,
			MAPPER.createObjectNode().put("filamentMultiplier", 12.0));
		assertThatThrownBy(() -> MaterialJson.validate(invalid))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Extrusion trim");
	}

	// ── outbound shape characterisation ─────────────────────────────────────
	// Nothing else guards the getMaterials wire shape today; this pins the key set so a field
	// rename or removal is caught here rather than silently breaking the UI at runtime.

	@Test
	void materialFieldsJsonHasExactlyTheExpectedKeys()
	{
		JsonNode json = MaterialJson.materialFieldsJson(baseMaterial());

		assertThat(fieldNames(json)).containsExactlyInAnyOrder(
			"name", "materialCode", "materialName", "densityGcm3", "brand", "category",
			"diameterMm", "filamentMultiplier", "feedRateMultiplier", "ambientTemperatureC",
			"firstLayerBedTemperatureC", "bedTemperatureC", "firstLayerNozzleTemperatureC",
			"nozzleTemperatureC", "displayColourHex", "costGbpPerKg", "defaultLengthM", "filled",
			"fanEnabled", "fanSpeedMinPct", "fanSpeedMaxPct", "bridgeFanSpeedPct", "fanFullLayer");
	}

	@Test
	void materialSummaryJsonAddsIdentityAndOriginFields()
	{
		var entry = new org.rbxslicer.material.MaterialEntry(baseMaterial(),
			org.rbxslicer.material.MaterialOrigin.DEFAULT);

		JsonNode json = MaterialJson.materialSummaryJson(entry, false);

		assertThat(json.get("id").asText()).isEqualTo("RBX-PLA-A50001");
		assertThat(json.get("origin").asText()).isEqualTo("DEFAULT");
		assertThat(json.has("mutable")).isTrue();
		assertThat(json.has("deletable")).isTrue();
		assertThat(json.has("resettable")).isTrue();
		assertThat(json.has("original")).isFalse();
	}

	@Test
	void materialSummaryJsonIncludesOriginalOnlyWhenOverridden()
	{
		RbxMaterial def = baseMaterial();
		RbxMaterial override = def.copy(def.getId(), "Overridden name");
		var entry = new org.rbxslicer.material.MaterialEntry(override,
			org.rbxslicer.material.MaterialOrigin.OVERRIDDEN, def);

		JsonNode json = MaterialJson.materialSummaryJson(entry, false);

		assertThat(json.has("original")).isTrue();
		assertThat(json.get("original").get("name").asText()).isEqualTo(def.getName());
	}

	@Test
	void materialSummaryJsonReflectsTheFavouriteFlagPassedIn()
	{
		var entry = new org.rbxslicer.material.MaterialEntry(baseMaterial(),
			org.rbxslicer.material.MaterialOrigin.DEFAULT);

		assertThat(MaterialJson.materialSummaryJson(entry, true).get("favourite").asBoolean()).isTrue();
		assertThat(MaterialJson.materialSummaryJson(entry, false).get("favourite").asBoolean()).isFalse();
	}

	@Test
	void materialSummaryJsonsOriginalBlockHasNoFavouriteKey()
	{
		// The shadowed default has no independent favourite state — a material id is global
		// across DEFAULT/OVERRIDDEN/USER, so there is only ever one favourite flag per id.
		RbxMaterial def = baseMaterial();
		RbxMaterial override = def.copy(def.getId(), "Overridden name");
		var entry = new org.rbxslicer.material.MaterialEntry(override,
			org.rbxslicer.material.MaterialOrigin.OVERRIDDEN, def);

		JsonNode json = MaterialJson.materialSummaryJson(entry, true);

		assertThat(json.get("original").has("favourite")).isFalse();
	}

	// ── part cooling ────────────────────────────────────────────────────────

	@Test
	void materialFieldsJsonEmitsTheEffectiveCoolingValues()
	{
		// PLA has no overrides, so the type default (100/100/100/layer 2) is what the UI sees
		JsonNode json = MaterialJson.materialFieldsJson(baseMaterial());

		assertThat(json.get("fanEnabled").asBoolean()).isTrue();
		assertThat(json.get("fanSpeedMinPct").asInt()).isEqualTo(100);
		assertThat(json.get("fanSpeedMaxPct").asInt()).isEqualTo(100);
		assertThat(json.get("bridgeFanSpeedPct").asInt()).isEqualTo(100);
		assertThat(json.get("fanFullLayer").asInt()).isEqualTo(2);

		JsonNode overridden = MaterialJson.materialFieldsJson(baseMaterial().withCooling(null, null, 40, null, null));
		assertThat(overridden.get("fanSpeedMaxPct").asInt()).isEqualTo(40);
		assertThat(overridden.get("fanSpeedMinPct").asInt()).isEqualTo(100); // still inherited
	}

	@Test
	void materialTypeJsonCarriesTheTypesDefaultCooling()
	{
		JsonNode abs = MaterialJson.materialTypeJson(MaterialType.ABS).get("cooling");

		assertThat(abs.get("fanSpeedMinPct").asInt()).isEqualTo(15);
		assertThat(abs.get("fanSpeedMaxPct").asInt()).isEqualTo(40);
		assertThat(abs.get("bridgeFanSpeedPct").asInt()).isEqualTo(60);
		assertThat(abs.get("fanFullLayer").asInt()).isEqualTo(3);
		assertThat(abs.get("fanEnabled").asBoolean()).isTrue();
	}

	@Test
	void applyPatchStoresACoolingValueThatDiffersFromTheTypeDefaultAsAnOverride() throws Exception
	{
		ObjectNode patch = MAPPER.createObjectNode().put("fanSpeedMaxPct", 70).put("fanEnabled", false);

		RbxMaterial patched = MaterialJson.applyPatch(baseMaterial(), patch);

		assertThat(patched.getFanSpeedMaxPctOverride()).isEqualTo(70);
		assertThat(patched.getFanEnabledOverride()).isFalse();
		assertThat(patched.getFanSpeedMinPctOverride()).isNull();
	}

	@Test
	void applyPatchStoresACoolingValueEqualToTheTypeDefaultAsInherit() throws Exception
	{
		// the user typed 100 into a PLA material (default 100) — that must stay "inherit", not become a pin
		RbxMaterial overridden = baseMaterial().withCooling(null, null, 40, null, null);
		ObjectNode patch = MAPPER.createObjectNode().put("fanSpeedMaxPct", 100);

		RbxMaterial patched = MaterialJson.applyPatch(overridden, patch);

		assertThat(patched.getFanSpeedMaxPctOverride()).isNull();
		assertThat(patched.getCooling().fanSpeedMaxPct()).isEqualTo(100);
	}

	@Test
	void applyPatchKeepsExistingCoolingOverridesWhenThePatchOmitsThem() throws Exception
	{
		RbxMaterial overridden = baseMaterial().withCooling(null, 30, 50, null, 4);

		RbxMaterial patched = MaterialJson.applyPatch(overridden, MAPPER.createObjectNode().put("name", "Renamed"));

		assertThat(patched.getFanSpeedMinPctOverride()).isEqualTo(30);
		assertThat(patched.getFanSpeedMaxPctOverride()).isEqualTo(50);
		assertThat(patched.getFanFullLayerOverride()).isEqualTo(4);
	}

	@Test
	void validateRejectsAMinimumFanSpeedAboveTheMaximum()
	{
		// PLA inherits min 100, so overriding only the max to 40 makes an impossible pair
		RbxMaterial bad = baseMaterial().withCooling(null, null, 40, null, null);

		assertThatThrownBy(() -> MaterialJson.validate(bad))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("Minimum fan speed must not exceed the maximum");
	}

	@Test
	void validateRejectsFanSpeedsOutsideZeroToOneHundred()
	{
		assertThatThrownBy(() -> MaterialJson.validate(baseMaterial().withCooling(null, null, 120, null, null)))
			.hasMessageContaining("Maximum fan speed");
		assertThatThrownBy(() -> MaterialJson.validate(baseMaterial().withCooling(null, null, null, -5, null)))
			.hasMessageContaining("Bridge fan speed");
		assertThatThrownBy(() -> MaterialJson.validate(baseMaterial().withCooling(null, null, null, null, 101)))
			.hasMessageContaining("Full-speed layer");
	}

	@Test
	void validateAcceptsEveryMaterialTypesOwnDefaults()
	{
		for (MaterialType type : MaterialType.values())
			MaterialJson.validate(new RbxMaterial("X", "x", type, "", "", 1.75f, 1f, 1f, 30, 60, 55, 220, 215,
				"888780", 20f, 240, false));
	}

	private static java.util.Set<String> fieldNames(JsonNode json)
	{
		java.util.Set<String> names = new java.util.HashSet<>();
		json.fieldNames().forEachRemaining(names::add);
		return names;
	}
}
