package org.rbxslicer.browser;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.printhead.Nozzle;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * The outbound JSON shape for one print head in the library screen. Display labels (e.g.
 * "Single material") are the UI's job — {@code type} is the bare {@code HeadType} constant name.
 */
final class PrintHeadJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private PrintHeadJson() {}

	/**
	 * {@code maxTemperatureC} is the highest heater cutoff, or {@code null} for a head with no
	 * heaters. {@code nozzleDiametersMm} is in nozzle order, one entry per orifice (so a
	 * single-material head with two nozzles on one extruder reports two).
	 */
	static ObjectNode printHeadSummaryJson(RbxPrintHead head)
	{
		ArrayNode diameters = MAPPER.createArrayNode();
		for (Nozzle nozzle : head.getNozzles())
			diameters.add(nozzle.getDiameterMm());

		Integer maxTemperatureC = head.getNozzleHeaters().stream()
			.map(NozzleHeater::getMaximumTemperatureC)
			.max(Integer::compare)
			.orElse(null);

		ObjectNode json = MAPPER.createObjectNode()
			.put("id", head.getId())
			.put("name", head.getName())
			.put("description", head.getDescription())
			.put("type", head.getType().name())
			.put("hardened", head.isHardened());
		json.set("nozzleDiametersMm", diameters);
		json.put("heaterCount", head.getNozzleHeaters().size());
		json.put("maxTemperatureC", maxTemperatureC);
		return json;
	}
}
