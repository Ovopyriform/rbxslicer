package org.rbxslicer.project.data;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * One node in the bed placement tree — either a leaf model ({@link ModelPlacementNode}) or a
 * group of children ({@link GroupPlacementNode}). Replaces the flat
 * {@code modelId}/{@code groups}/{@code groupTransforms} scheme a prior version of this format
 * used to encode a JavaFX scene graph — see {@code RBXPROJ_FORMAT.md}.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes({
		@JsonSubTypes.Type(value = ModelPlacementNode.class, name = "model"),
		@JsonSubTypes.Type(value = GroupPlacementNode.class, name = "group")
})
public sealed interface PlacementNode permits ModelPlacementNode, GroupPlacementNode {

	ModelTransformData transform();
}
