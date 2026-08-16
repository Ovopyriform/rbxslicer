package org.rbxslicer.project.data;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Bed placements, as a tree of {@link PlacementNode}s — one entry per item placed directly on the
 * bed, each either a leaf {@link ModelPlacementNode} or a {@link GroupPlacementNode} whose
 * children may themselves be groups. Written to {@code placements.json}.
 *
 * <p>Carries no {@code version} of its own — it is written atomically alongside
 * {@code project.json} by {@link org.rbxslicer.project.RbxprojWriter#write}, so
 * {@code project.json}'s {@code version} governs both; see {@code RBXPROJ_FORMAT.md}.
 */
public class PlacementsData {

	public final List<PlacementNode> placements;

	@JsonCreator
	public PlacementsData(@JsonProperty("placements") List<PlacementNode> placements) {
		this.placements = placements != null ? placements : new ArrayList<>();
	}
}
