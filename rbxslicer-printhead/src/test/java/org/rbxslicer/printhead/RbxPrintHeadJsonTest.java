package org.rbxslicer.printhead;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Verifies {@link RbxPrintHead} round-trips through JSON and that its field names — a stable
 * on-disk contract for {@code .rbxprinthead} files — match what {@link RbxPrintHeadCodec} writes.
 */
class RbxPrintHeadJsonTest
{
	private static RbxPrintHead sample()
	{
		NozzleHeater heater = new NozzleHeater(260, 4380.0f, 19193.0f);
		Nozzle nozzle = new Nozzle(0.3f, 14f, 13f, 16f, 4f, 3.5f, 5.5f, -0.4f, -3f, 3f,
				1.1f, 0.7f, 2.0f, 0f, 0f, 0f, "E");

		return new RbxPrintHead("RBX01-SM", "Single Material 0.3mm 0.8mm", "A test head.", HeadType.SINGLE_MATERIAL_HEAD,
				ValveType.FITTED, true, 0.0f, List.of(heater), List.of(nozzle));
	}

	@Test
	void roundTripsThroughJson() throws Exception
	{
		RbxPrintHead original = sample();
		String json = RbxPrintHeadCodec.toJson(original);
		RbxPrintHead parsed = RbxPrintHeadCodec.read(new ByteArrayInputStream(json.getBytes()));

		assertThat(parsed.getId()).isEqualTo(original.getId());
		assertThat(parsed.getName()).isEqualTo(original.getName());
		assertThat(parsed.getType()).isEqualTo(original.getType());
		assertThat(parsed.getValves()).isEqualTo(original.getValves());
		assertThat(parsed.getDescription()).isEqualTo("A test head.");
		assertThat(parsed.isHardened()).isTrue();
		assertThat(parsed.getZReductionMm()).isEqualTo(original.getZReductionMm());
		assertThat(parsed.getNozzleHeaters()).hasSize(1);
		assertThat(parsed.getNozzles()).hasSize(1);
		assertThat(parsed.getNozzles().get(0).getAssociatedExtruder()).isEqualTo("E");
	}

	@Test
	void jsonFieldNamesMatchExpectedContract() throws Exception
	{
		String json = RbxPrintHeadCodec.toJson(sample());

		assertThat(json).contains("\"id\"");
		assertThat(json).contains("\"name\"");
		assertThat(json).contains("\"type\"");
		assertThat(json).contains("\"valves\"");
		assertThat(json).contains("\"description\"");
		assertThat(json).contains("\"hardened\"");
		assertThat(json).contains("\"zReductionMm\"");
		assertThat(json).contains("\"nozzleHeaters\"");
		assertThat(json).contains("\"nozzles\"");
		assertThat(json).contains("\"maximumTemperatureC\"");
		assertThat(json).contains("\"diameterMm\"");
		assertThat(json).contains("\"defaultXOffsetMm\"");
		assertThat(json).contains("\"associatedExtruder\"");
	}

	@Test
	void getNozzleIndexForExtruderFindsAssociatedNozzle()
	{
		RbxPrintHead head = sample();

		assertThat(head.getNozzleIndexForExtruder("E")).contains(0);
		assertThat(head.getNozzleIndexForExtruder("D")).isEmpty();
	}

	@Test
	void descriptionAndHardenedDefaultWhenAbsentFromJson() throws Exception
	{
		String json = RbxPrintHeadCodec.toJson(sample())
				.replaceAll("\\s*\"description\"\\s*:\\s*\"[^\"]*\",", "")
				.replaceAll("\\s*\"hardened\"\\s*:\\s*\\w+,", "");
		assertThat(json).doesNotContain("description").doesNotContain("hardened");

		RbxPrintHead parsed = RbxPrintHeadCodec.read(new ByteArrayInputStream(json.getBytes()));

		assertThat(parsed.getDescription()).isNull();
		assertThat(parsed.isHardened()).isFalse();
	}
}
