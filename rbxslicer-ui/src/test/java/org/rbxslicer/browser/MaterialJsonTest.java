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
			"nozzleTemperatureC", "displayColourHex", "costGbpPerKg", "defaultLengthM", "filled");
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

	private static java.util.Set<String> fieldNames(JsonNode json)
	{
		java.util.Set<String> names = new java.util.HashSet<>();
		json.fieldNames().forEachRemaining(names::add);
		return names;
	}
}
