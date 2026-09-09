package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;

import org.junit.jupiter.api.Test;

/**
 * Verifies parsing of the legacy {@code .roboxfilament} property-file format, including the
 * back-compat defaults for keys introduced in later legacy versions ({@code cost_gbp_per_kg},
 * {@code default_length_m}, {@code filled}) — the legacy loader crashed with a
 * {@code NullPointerException} when these were absent; this reader must fall back cleanly instead.
 */
class LegacyRoboxFilamentReaderTest
{
	private static InputStream fixture(String name)
	{
		return LegacyRoboxFilamentReaderTest.class.getResourceAsStream("/" + name);
	}

	@Test
	void parsesAllFieldsFromFullFixture() throws Exception
	{
		RbxMaterial material = LegacyRoboxFilamentReader.read(fixture("PLA - Robox Natural Clear (240m).roboxfilament"));

		assertThat(material.getName()).isEqualTo("Robox® Natural Clear");
		assertThat(material.getMaterial()).isEqualTo(MaterialType.PLA);
		assertThat(material.getId()).isEqualTo("RBX-PLA-NT001");
		assertThat(material.getBrand()).isEqualTo("Robox®");
		assertThat(material.getCategory()).isEqualTo("Generic");
		assertThat(material.getDiameterMm()).isEqualTo(1.75f);
		assertThat(material.getFilamentMultiplier()).isEqualTo(1.00f);
		assertThat(material.getFeedRateMultiplier()).isEqualTo(1.00f);
		assertThat(material.getAmbientTemperatureC()).isEqualTo(30);
		assertThat(material.getFirstLayerBedTemperatureC()).isEqualTo(65);
		assertThat(material.getBedTemperatureC()).isEqualTo(55);
		assertThat(material.getFirstLayerNozzleTemperatureC()).isEqualTo(220);
		assertThat(material.getNozzleTemperatureC()).isEqualTo(205);
		assertThat(material.getDisplayColourHex()).isEqualTo("FCFBED");
		assertThat(material.getCostGbpPerKg()).isEqualTo(37.89f);
		assertThat(material.getDefaultLengthM()).isEqualTo(240);
		assertThat(material.isFilled()).isFalse();
	}

	@Test
	void appliesDefaultsForOptionalKeysWhenAbsent() throws Exception
	{
		RbxMaterial material = LegacyRoboxFilamentReader.read(fixture("minimal.roboxfilament"));

		assertThat(material.getCostGbpPerKg()).isEqualTo(40f);
		assertThat(material.getDefaultLengthM()).isEqualTo(240);
		assertThat(material.isFilled()).isFalse();
	}

	@Test
	void unknownMaterialCodeFallsBackToSpecial() throws Exception
	{
		RbxMaterial material = LegacyRoboxFilamentReader.read(fixture("minimal.roboxfilament"));

		assertThat(material.getMaterial()).isEqualTo(MaterialType.SPC);
	}

	@Test
	void stripsLeadingHashFromDisplayColour() throws Exception
	{
		RbxMaterial material = LegacyRoboxFilamentReader.read(fixture("minimal.roboxfilament"));

		assertThat(material.getDisplayColourHex()).isEqualTo("112233");
	}

	@Test
	void malformedNumericFieldThrowsIOExceptionRatherThanNumberFormatException()
	{
		assertThatThrownBy(() -> LegacyRoboxFilamentReader.read(fixture("malformed-numeric.roboxfilament")))
				.isInstanceOf(IOException.class)
				.hasCauseInstanceOf(NumberFormatException.class);
	}
}
