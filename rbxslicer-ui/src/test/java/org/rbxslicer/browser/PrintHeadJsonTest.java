package org.rbxslicer.browser;

import java.util.List;

import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.Nozzle;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.ValveType;

import static org.assertj.core.api.Assertions.assertThat;

class PrintHeadJsonTest
{
	private static Nozzle nozzle(float diameterMm, String extruder)
	{
		return new Nozzle(diameterMm, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, extruder);
	}

	@Test
	void summaryReportsEveryNozzleInOrderAndTheHottestHeaterLimit()
	{
		RbxPrintHead dual = new RbxPrintHead("RBX01-DM", "Dual", "Two nozzles.", HeadType.DUAL_MATERIAL_HEAD,
			ValveType.FITTED, false, 0f,
			List.of(new NozzleHeater(260, 0f, 0f), new NozzleHeater(300, 0f, 0f)),
			List.of(nozzle(0.4f, "D"), nozzle(0.6f, "E")));

		ObjectNode json = PrintHeadJson.printHeadSummaryJson(dual);

		assertThat(json.get("id").asText()).isEqualTo("RBX01-DM");
		assertThat(json.get("description").asText()).isEqualTo("Two nozzles.");
		assertThat(json.get("type").asText()).isEqualTo("DUAL_MATERIAL_HEAD");
		assertThat(json.get("hardened").asBoolean()).isFalse();
		assertThat(json.get("heaterCount").asInt()).isEqualTo(2);
		assertThat(json.get("maxTemperatureC").asInt()).isEqualTo(300);
		assertThat(json.get("nozzleDiametersMm")).extracting(n -> n.floatValue()).containsExactly(0.4f, 0.6f);
	}

	@Test
	void summaryOfAHeadWithNoHeatersOrDescriptionUsesNullsNotZero()
	{
		RbxPrintHead bare = new RbxPrintHead("U1", "Bare", null, HeadType.STYLUS_HEAD,
			ValveType.NOT_FITTED, true, 0f, List.of(), List.of());

		ObjectNode json = PrintHeadJson.printHeadSummaryJson(bare);

		assertThat(json.get("description").isNull()).isTrue();
		assertThat(json.get("maxTemperatureC").isNull()).isTrue();
		assertThat(json.get("heaterCount").asInt()).isZero();
		assertThat(json.get("hardened").asBoolean()).isTrue();
		assertThat(json.get("nozzleDiametersMm")).isEmpty();
	}
}
