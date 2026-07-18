package org.rbxslicer.printhead;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;

import org.junit.jupiter.api.Test;

/**
 * Verifies parsing of the legacy {@code .roboxhead} format — already JSON, but with unit-less
 * nozzle field names and no {@code id}/{@code name} of its own (the caller must supply a name;
 * {@code typeCode} becomes the id).
 */
class LegacyRoboxHeadReaderTest
{
	private static InputStream fixture(String name)
	{
		return LegacyRoboxHeadReaderTest.class.getResourceAsStream("/" + name);
	}

	@Test
	void parsesDualMaterialHeadFixture() throws Exception
	{
		RbxPrintHead head = LegacyRoboxHeadReader.read(fixture("Dual Material 0.4mm 0.4mm.roboxhead"), "Dual Material 0.4mm 0.4mm");

		assertThat(head.getId()).isEqualTo("RBX01-DM");
		assertThat(head.getName()).isEqualTo("Dual Material 0.4mm 0.4mm");
		assertThat(head.getType()).isEqualTo(HeadType.DUAL_MATERIAL_HEAD);
		assertThat(head.getValves()).isEqualTo(ValveType.FITTED);
		assertThat(head.getZReductionMm()).isEqualTo(0.0f);
		assertThat(head.getNozzleHeaters()).hasSize(2);
		assertThat(head.getNozzleHeaters().get(0).getMaximumTemperatureC()).isEqualTo(280);
		assertThat(head.getNozzleHeaters().get(0).getBeta()).isEqualTo(4380.0f);
		assertThat(head.getNozzleHeaters().get(0).getTcal()).isEqualTo(19193.0f);
		assertThat(head.getNozzles()).hasSize(2);

		Nozzle nozzleD = head.getNozzles().get(0);
		assertThat(nozzleD.getDiameterMm()).isEqualTo(0.4f);
		assertThat(nozzleD.getDefaultXOffsetMm()).isEqualTo(14f);
		assertThat(nozzleD.getMinXOffsetMm()).isEqualTo(13f);
		assertThat(nozzleD.getMaxXOffsetMm()).isEqualTo(16f);
		assertThat(nozzleD.getAssociatedExtruder()).isEqualTo("D");

		Nozzle nozzleE = head.getNozzles().get(1);
		assertThat(nozzleE.getAssociatedExtruder()).isEqualTo("E");
	}

	@Test
	void parsesSingleNozzleHeadFixtureWithNoValves() throws Exception
	{
		RbxPrintHead head = LegacyRoboxHeadReader.read(fixture("SingleLite.roboxhead"), "SingleLite");

		assertThat(head.getId()).isEqualTo("RBXDV-S3");
		assertThat(head.getType()).isEqualTo(HeadType.SINGLE_MATERIAL_HEAD);
		assertThat(head.getValves()).isEqualTo(ValveType.NOT_FITTED);
		assertThat(head.getZReductionMm()).isEqualTo(4.0f);
		assertThat(head.getNozzleHeaters()).hasSize(1);
		assertThat(head.getNozzles()).hasSize(1);
		assertThat(head.getNozzles().get(0).getAssociatedExtruder()).isEqualTo("E");
	}

	@Test
	void derivesNameFromFileNameWhenReadingByPath() throws Exception
	{
		java.nio.file.Path path = java.nio.file.Path.of(
				LegacyRoboxHeadReaderTest.class.getResource("/SingleLite.roboxhead").toURI());

		RbxPrintHead head = LegacyRoboxHeadReader.read(path);

		assertThat(head.getName()).isEqualTo("SingleLite");
	}
}
