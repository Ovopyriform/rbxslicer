package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

class MaterialDigestTest {

	private static RbxMaterial material(String name, String colour, int nozzleC, float filamentMultiplier) {
		return new RbxMaterial("id", name, MaterialType.PLA, "brand", "category", 1.75f, filamentMultiplier, 1.0f,
				20, 60, 60, nozzleC, nozzleC, colour, 20.0f, 240, false);
	}

	@Test
	void sameContentGivesTheSameDigest() {
		assertThat(MaterialDigest.of(material("a", "FFFFFF", 210, 1.0f)))
				.isEqualTo(MaterialDigest.of(material("a", "FFFFFF", 210, 1.0f)));
	}

	@Test
	void aChangedTemperatureChangesTheDigest() {
		assertThat(MaterialDigest.of(material("a", "FFFFFF", 210, 1.0f)))
				.isNotEqualTo(MaterialDigest.of(material("a", "FFFFFF", 220, 1.0f)));
	}

	@Test
	void aChangedCalibrationScalarChangesTheDigest() {
		assertThat(MaterialDigest.of(material("a", "FFFFFF", 210, 1.0f)))
				.isNotEqualTo(MaterialDigest.of(material("a", "FFFFFF", 210, 0.95f)));
	}

	@Test
	void displayOnlyFieldsDoNotChangeTheDigest() {
		assertThat(MaterialDigest.of(material("a", "FFFFFF", 210, 1.0f)))
				.isEqualTo(MaterialDigest.of(material("renamed", "000000", 210, 1.0f)));
	}

	@Test
	void aCoolingOverrideChangesTheDigest() {
		RbxMaterial base = material("a", "FFFFFF", 210, 1.0f);

		assertThat(MaterialDigest.of(base.withCooling(null, null, 40, null, null)))
				.isNotEqualTo(MaterialDigest.of(base));
	}

	@Test
	void anOverrideEqualToTheTypeDefaultDoesNotChangeTheDigest() {
		RbxMaterial base = material("a", "FFFFFF", 210, 1.0f);
		int typeDefault = MaterialType.PLA.getDefaultCooling().fanSpeedMaxPct();

		assertThat(MaterialDigest.of(base.withCooling(null, null, typeDefault, null, null)))
				.isEqualTo(MaterialDigest.of(base));
	}
}
