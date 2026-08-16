package org.rbxslicer.project;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.project.data.GroupPlacementNode;
import org.rbxslicer.project.data.ModelFileEntry;
import org.rbxslicer.project.data.ModelPlacementNode;
import org.rbxslicer.project.data.ModelTransformData;
import org.rbxslicer.project.data.ModelsManifest;
import org.rbxslicer.project.data.PlacementNode;
import org.rbxslicer.project.data.PlacementsData;

class GeometryHasherTest {

	private static final ModelTransformData IDENTITY = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0);

	private static ModelsManifest manifestWithHash(String path, String hash) {
		return new ModelsManifest(List.of(new ModelFileEntry(path, "part.stl", hash)));
	}

	/**
	 * Computed once from the fixture below and hardcoded here — this is the actual pin. A failure
	 * means {@link GeometryHasher}'s canonical rendering changed, which silently invalidates every
	 * cached slice ever written; treat that as a signal to scrutinise the change, not to casually
	 * update this literal.
	 */
	private static final String PINNED_HASH =
			"sha256:7b75a2aa9c8b00d93d1e9532a4856b3744ee6f1884d1c51e9e4868973711b295";

	@Test
	void pinnedHashForAKnownFixture() {
		PlacementsData placements = new PlacementsData(List.of(
				new ModelPlacementNode("models/a-part.stl", "part", 0, IDENTITY)));
		ModelsManifest manifest = manifestWithHash("models/a-part.stl", "deadbeef");

		String hash = GeometryHasher.hash(placements, manifest);

		assertThat(hash).isEqualTo(PINNED_HASH);
	}

	@Test
	void stableAcrossSiblingReorderAtRoot() {
		ModelPlacementNode a = new ModelPlacementNode("models/a.stl", "a", 0, IDENTITY);
		ModelPlacementNode b = new ModelPlacementNode("models/b.stl", "b", 1, IDENTITY);
		ModelsManifest manifest = new ModelsManifest(List.of(
				new ModelFileEntry("models/a.stl", "a.stl", "hashA"),
				new ModelFileEntry("models/b.stl", "b.stl", "hashB")));

		String forward = GeometryHasher.hash(new PlacementsData(List.of(a, b)), manifest);
		String reversed = GeometryHasher.hash(new PlacementsData(List.of(b, a)), manifest);

		assertThat(forward).isEqualTo(reversed);
	}

	@Test
	void stableAcrossSiblingReorderWithinAGroup() {
		ModelPlacementNode a = new ModelPlacementNode("models/a.stl", "a", 0, IDENTITY);
		ModelPlacementNode b = new ModelPlacementNode("models/b.stl", "b", 1, IDENTITY);
		ModelsManifest manifest = new ModelsManifest(List.of(
				new ModelFileEntry("models/a.stl", "a.stl", "hashA"),
				new ModelFileEntry("models/b.stl", "b.stl", "hashB")));

		PlacementNode groupForward = new GroupPlacementNode(IDENTITY, List.of(a, b));
		PlacementNode groupReversed = new GroupPlacementNode(IDENTITY, List.of(b, a));

		String forward = GeometryHasher.hash(new PlacementsData(List.of(groupForward)), manifest);
		String reversed = GeometryHasher.hash(new PlacementsData(List.of(groupReversed)), manifest);

		assertThat(forward).isEqualTo(reversed);
	}

	@Test
	void changesWhenATransformMoves() {
		ModelsManifest manifest = manifestWithHash("models/a.stl", "hashA");
		String before = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "a", 0, IDENTITY))), manifest);
		String afterMove = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "a", 0,
						new ModelTransformData(10, 0, 0, 1, 1, 1, 0, 0, 0)))), manifest);

		assertThat(before).isNotEqualTo(afterMove);
	}

	@Test
	void changesWhenExtruderReassigned() {
		ModelsManifest manifest = manifestWithHash("models/a.stl", "hashA");
		String extruder0 = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "a", 0, IDENTITY))), manifest);
		String extruder1 = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "a", 1, IDENTITY))), manifest);

		assertThat(extruder0).isNotEqualTo(extruder1);
	}

	@Test
	void changesWhenReferencedFileContentHashChanges() {
		PlacementsData placements = new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "a", 0, IDENTITY)));

		String beforeSwap = GeometryHasher.hash(placements, manifestWithHash("models/a.stl", "hashA"));
		String afterSwap = GeometryHasher.hash(placements, manifestWithHash("models/a.stl", "hashB"));

		assertThat(beforeSwap).isNotEqualTo(afterSwap);
	}

	@Test
	void ignoresModelNameChange() {
		ModelsManifest manifest = manifestWithHash("models/a.stl", "hashA");
		String named1 = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "widget", 0, IDENTITY))), manifest);
		String named2 = GeometryHasher.hash(new PlacementsData(List.of(
				new ModelPlacementNode("models/a.stl", "renamed widget", 0, IDENTITY))), manifest);

		assertThat(named1).isEqualTo(named2);
	}
}
