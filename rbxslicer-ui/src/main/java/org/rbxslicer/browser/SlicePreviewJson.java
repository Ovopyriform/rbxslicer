package org.rbxslicer.browser;

import java.util.List;
import java.util.Map;

import org.rbxslicer.postprocessor.stats.PrintJobStatistics;
import org.rbxslicer.project.data.GcodeMaterialRecord;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The Preview screen's {@code SlicePreview} wire shape (see {@code bridge-contract.js}): what the
 * viewport and the side panel need to know about a sliced {@link GcodeToolpath}, apart from the
 * segment buffers themselves, which are fetched as binary from {@link SlicePreviewResourceHandler}.
 */
final class SlicePreviewJson
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** Robox filament is 1.75 mm; the cross-section turns extruded volume back into a length of reel. */
	private static final double FILAMENT_AREA_MM2 = Math.PI * 0.875 * 0.875;

	private SlicePreviewJson()
	{
	}

	/**
	 * @param materials the cached slice's materials, positional by extruder (E first, D second);
	 *        entries may be {@code null}, and the list may be shorter than two
	 */
	static ObjectNode of(GcodeToolpath path, List<GcodeMaterialRecord> materials, String slicedAt)
	{
		return of(path, materials, slicedAt, SlicePreviewResourceHandler.URL_PREFIX, slicedAt);
	}

	/**
	 * @param urlPrefix where the three buffers are served from, ending in {@code /}
	 * @param rev       busts the browser's cache for the buffers: the slice's time for a project, the
	 *                  job's id for a print (two printers can print the same slice)
	 */
	static ObjectNode of(GcodeToolpath path, List<GcodeMaterialRecord> materials, String slicedAt, String urlPrefix,
			String rev)
	{
		PrintJobStatistics stats = path.statistics();
		String query = "?rev=" + java.net.URLEncoder.encode(rev, java.nio.charset.StandardCharsets.UTF_8);
		ObjectNode json = MAPPER.createObjectNode();
		json.put("slicedAt", slicedAt);
		json.put("extrusionsUrl", urlPrefix + SlicePreviewResourceHandler.EXTRUSIONS + query);
		json.put("travelsUrl", urlPrefix + SlicePreviewResourceHandler.TRAVELS + query);
		json.put("timelineUrl", urlPrefix + SlicePreviewResourceHandler.TIMELINE + query);
		json.put("predictedDuration", stats.getPredictedDuration());
		json.put("duration", path.duration());
		json.put("toolChanges", path.toolChanges());
		json.putObject("speed").put("min", path.minSpeed()).put("max", path.maxSpeed());

		ArrayNode layers = json.putArray("layers");
		List<GcodeToolpath.Layer> parsed = path.layers();
		for (int i = 0; i < parsed.size(); i++)
		{
			GcodeToolpath.Layer layer = parsed.get(i);
			layers.addObject()
					.put("z", layer.z())
					.put("height", layer.height())
					.put("extrusionEnd", layer.extrusionEnd())
					.put("travelEnd", layer.travelEnd())
					.put("timeStart", layer.timeStart())
					.put("timeEnd", layer.timeEnd())
					.put("seconds", secondsOfLayer(stats, i));
		}

		ArrayNode waits = json.putArray("waits");
		for (GcodeToolpath.Wait wait : path.waits())
			waits.addObject().put("start", wait.start()).put("end", wait.end()).put("kind", wait.kind());

		ArrayNode typeVolumes = json.putArray("typeVolumes");
		for (double volume : path.volumeByType())
			typeVolumes.add(volume);

		ArrayNode nozzles = json.putArray("nozzles");
		for (int tool = 0; tool < path.volumeByTool().length; tool++)
			nozzles.addObject()
					.put("index", tool)
					.put("volume", path.volumeByTool()[tool])
					.put("extruder", path.extruderByTool()[tool]);

		ArrayNode reels = json.putArray("reels");
		double[] measured = path.volumeByExtruder();
		// the post processor's own accounting (purges included) is what the printer will consume
		double[] volumes = {
				stats.geteVolumeUsed() > 0 ? stats.geteVolumeUsed() : measured[0],
				stats.getdVolumeUsed() > 0 ? stats.getdVolumeUsed() : measured[1] };
		for (int extruder = 0; extruder < volumes.length; extruder++)
		{
			if (volumes[extruder] <= 0)
				continue;
			GcodeMaterialRecord material = extruder < materials.size() ? materials.get(extruder) : null;
			ObjectNode reel = reels.addObject();
			reel.put("extruder", extruder);
			reel.put("name", material == null ? null : material.name());
			reel.put("colourHex", material == null ? null : material.colourHex());
			reel.put("volumeMm3", volumes[extruder]);
			reel.put("lengthM", volumes[extruder] / FILAMENT_AREA_MM2 / 1000.0);
			if (material != null && material.materialType() != null)
				reel.put("grams", volumes[extruder] / 1000.0 * material.materialType().getDensity());
			else
				reel.putNull("grams");
		}
		return json;
	}

	/** Predicted seconds for one layer: the extruder-dependent and -independent parts summed. */
	static double secondsOfLayer(PrintJobStatistics stats, int layer)
	{
		return valueOf(stats.getLayerNumberToPredictedDuration_E_FeedrateDependent(), layer)
				+ valueOf(stats.getLayerNumberToPredictedDuration_D_FeedrateDependent(), layer)
				+ valueOf(stats.getLayerNumberToPredictedDuration_FeedrateIndependent(), layer);
	}

	private static double valueOf(Map<Integer, Double> byLayer, int layer)
	{
		if (byLayer == null)
			return 0;
		Double value = byLayer.get(layer);
		return value == null ? 0 : value;
	}
}
