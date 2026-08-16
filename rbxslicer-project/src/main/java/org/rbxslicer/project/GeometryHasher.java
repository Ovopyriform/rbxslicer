package org.rbxslicer.project;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import org.rbxslicer.project.data.GroupPlacementNode;
import org.rbxslicer.project.data.ModelFileEntry;
import org.rbxslicer.project.data.ModelPlacementNode;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementNode;
import org.rbxslicer.project.data.PlacementsData;

/**
 * Hashes the geometric inputs to a slice — the placement tree plus the content hash of every
 * referenced model file — so a change to any of them (move, rotate, reassign an extruder, swap a
 * model's content) is detectable as gcode staleness. See {@code RBXPROJ_FORMAT.md}.
 *
 * <p>Deliberately excludes {@link ModelPlacementNode#modelName} (display only, no geometric
 * effect). Sibling order in both the root placement list and a group's children is not geometric
 * either — each level is rendered then sorted lexically before hashing, so reordering siblings
 * (e.g. after a load/save round trip through a scene graph with no stable ordering guarantee)
 * does not change the hash. Doubles are rendered via {@link Double#toString(double)} — deterministic
 * per value and locale-independent, unlike {@code String.format}.
 */
public final class GeometryHasher {

	private GeometryHasher() {
	}

	/**
	 * @param placements the bed placement tree
	 * @param manifest   the archive's model manifest, used to fold each referenced model file's
	 *                   content hash into the geometry hash — a model swapped for different content
	 *                   at the same archive path must also register as a geometry change
	 * @return a {@code "sha256:<hex>"} digest of the canonical rendering
	 */
	public static String hash(PlacementsData placements, ModelsManifest manifest) {
		Map<String, String> contentHashByPath = new HashMap<>();
		for (ModelFileEntry entry : manifest.entries)
			contentHashByPath.put(entry.filePath, entry.contentHash);

		List<String> renderedRoots = new ArrayList<>();
		for (PlacementNode root : placements.placements)
			renderedRoots.add(render(root, contentHashByPath));
		Collections.sort(renderedRoots);

		StringBuilder canonical = new StringBuilder();
		for (String rendered : renderedRoots)
			canonical.append(rendered).append('\n');

		return "sha256:" + sha256Hex(canonical.toString());
	}

	private static String render(PlacementNode node, Map<String, String> contentHashByPath) {
		if (node instanceof ModelPlacementNode model) {
			String contentHash = contentHashByPath.getOrDefault(model.modelFile, "");
			return "model|" + model.modelFile + "|" + model.extruder + "|"
					+ renderTransform(model.transform) + "|" + contentHash;
		}
		if (node instanceof GroupPlacementNode group) {
			List<String> renderedChildren = new ArrayList<>();
			for (PlacementNode child : group.children)
				renderedChildren.add(render(child, contentHashByPath));
			Collections.sort(renderedChildren);
			return "group|" + renderTransform(group.transform) + "|[" + String.join(",", renderedChildren) + "]";
		}
		throw new IllegalStateException("Unknown placement node type: " + node.getClass());
	}

	private static String renderTransform(ModelTransformData t) {
		if (t == null)
			return "null";
		return Double.toString(t.x) + "," + Double.toString(t.y) + "," + Double.toString(t.z) + ","
				+ Double.toString(t.xScale) + "," + Double.toString(t.yScale) + "," + Double.toString(t.zScale) + ","
				+ Double.toString(t.rotationTurn) + "," + Double.toString(t.rotationLean) + "," + Double.toString(t.rotationTwist);
	}

	private static String sha256Hex(String canonical) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException e) {
			throw new RuntimeException("SHA-256 unavailable", e);
		}
	}
}
