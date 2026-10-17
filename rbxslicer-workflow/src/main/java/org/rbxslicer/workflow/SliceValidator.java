package org.rbxslicer.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.rbxslicer.curaengine.arcus.ArcusMesh;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectModel;

/**
 * Checks a slice can only fail for reasons the user can act on, before any CuraEngine time is
 * spent — the counterpart of legacy's {@code GCodeGeneratorManager.modelIsSuitable}. Without it, a
 * model off the bed was found only after a full slice, when the post processor threw on the
 * out-of-bounds gcode, and a model whose file could not be read was silently left out of the print.
 *
 * <p>Deliberately not checked here: whether a reel is loaded or a filled material suits the head.
 * Legacy let those be sliced (for a preview) and blocked only printing, which belongs to the print
 * path, not this one.
 */
public final class SliceValidator
{
	/** Float and rounding slack: the UI clamps a model flush to a wall, so its bounds sit on the limit. */
	private static final double TOLERANCE_MM = 0.05;

	/** Cura's raft thickness settings; their sum plus {@code raft_airgap} is how far a raft lifts the model. */
	private static final String RAFT_BASE = "raft_base_thickness";
	private static final String RAFT_INTERFACE_LAYERS = "raft_interface_layers";
	private static final String RAFT_INTERFACE_THICKNESS = "raft_interface_thickness";
	private static final String RAFT_SURFACE_LAYERS = "raft_surface_layers";
	private static final String RAFT_SURFACE_THICKNESS = "raft_surface_thickness";
	private static final String RAFT_AIRGAP = "raft_airgap";

	private SliceValidator()
	{
	}

	/**
	 * @param project the project being sliced
	 * @param loadedMeshes the leaf models whose geometry loaded — see {@code ProjectMeshLoader.loadAll}
	 * @param placedMeshes the meshes as they will be sent to CuraEngine, i.e. already in bed
	 *        coordinates (front-left origin)
	 * @param engineSettings the global settings the slice will send to CuraEngine — the raft and
	 *        spiral height allowance is read from what the engine will actually use, so a material
	 *        hack that changes the raft is counted
	 * @return one human-readable problem per issue; empty when the slice may proceed
	 */
	public static List<String> validate(IProject project, Map<IProjectModel, TriangleMesh> loadedMeshes,
			List<ArcusMesh> placedMeshes, PrintContext context, Map<String, String> engineSettings)
	{
		List<String> problems = new ArrayList<>();

		for (IProjectModel root : project.getTopLevelModels())
			for (IProjectModel leaf : root.getLeafModels())
				if (!loadedMeshes.containsKey(leaf))
					problems.add("Model '" + leaf.getModelName() + "' could not be read, so it would be missing from the print");

		double width = context.printer().getPrintVolumeWidthMm();
		double depth = context.printer().getPrintVolumeDepthMm();
		double allowance = heightAllowance(engineSettings);
		double height = context.printer().getPrintVolumeHeightMm() - context.head().getZReductionMm() - allowance;

		for (ArcusMesh mesh : placedMeshes)
		{
			double[] min = { Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE };
			double[] max = { -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE };
			float[] vertices = mesh.vertices();
			for (int i = 0; i + 2 < vertices.length; i += 3)
				for (int axis = 0; axis < 3; axis++)
				{
					min[axis] = Math.min(min[axis], vertices[i + axis]);
					max[axis] = Math.max(max[axis], vertices[i + axis]);
				}
			if (vertices.length == 0)
				continue;

			List<String> outside = new ArrayList<>();
			if (min[0] < -TOLERANCE_MM || max[0] > width + TOLERANCE_MM)
				outside.add(String.format("X %.1f to %.1f (bed is 0 to %.0f)", min[0], max[0], width));
			if (min[1] < -TOLERANCE_MM || max[1] > depth + TOLERANCE_MM)
				outside.add(String.format("Y %.1f to %.1f (bed is 0 to %.0f)", min[1], max[1], depth));
			if (min[2] < -TOLERANCE_MM || max[2] > height + TOLERANCE_MM)
				outside.add(String.format("Z %.1f to %.1f (%s)", min[2], max[2], heightLimitNote(height, allowance)));
			if (!outside.isEmpty())
				problems.add("Model '" + mesh.name() + "' is outside the print volume: " + String.join("; ", outside));
		}

		return problems;
	}

	/**
	 * Extra height the print takes above the model's own top, which the model's height limit must
	 * leave room for. A raft lifts the model by its base, interface and surface thicknesses plus the
	 * air gap (measured against the real engine: each quality's MAXZ rose by exactly that sum). A
	 * spiralised print ends on a ramp that can finish up to a layer above the model — the one case
	 * the layer rounding matters enough to reserve for, as legacy's {@code modelIsSuitable} did
	 * (it used a flat 0.5 mm with a TODO to derive it; a layer height is what the engine measured).
	 */
	static double heightAllowance(Map<String, String> settings)
	{
		if ("raft".equals(settings.get("adhesion_type")))
			return number(settings, RAFT_BASE)
					+ number(settings, RAFT_INTERFACE_LAYERS) * number(settings, RAFT_INTERFACE_THICKNESS)
					+ number(settings, RAFT_SURFACE_LAYERS) * number(settings, RAFT_SURFACE_THICKNESS)
					+ number(settings, RAFT_AIRGAP);
		if ("True".equalsIgnoreCase(settings.get("magic_spiralize")))
			return number(settings, "layer_height");
		return 0;
	}

	private static double number(Map<String, String> settings, String key)
	{
		String value = settings.get(key);
		if (value == null)
			return 0;
		try
		{
			return Double.parseDouble(value);
		}
		catch (NumberFormatException e)
		{
			throw new IllegalStateException("Setting '" + key + "' is not a number: " + value, e);
		}
	}

	private static String heightLimitNote(double limit, double allowance)
	{
		if (allowance <= 0)
			return String.format("this head can print up to %.1f", limit);
		return String.format("this head can print up to %.1f once %.2f is reserved for the raft or spiral", limit, allowance);
	}
}
