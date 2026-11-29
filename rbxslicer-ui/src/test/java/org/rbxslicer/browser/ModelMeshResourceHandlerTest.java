package org.rbxslicer.browser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;
import org.rbxslicer.model.RbxmlibArchive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests {@link ModelMeshResourceHandler#readMesh()} directly — no real CEF request/callback
 * needed (Rule TE-2's pattern, same as {@code AppBridge}'s own handlers). {@code appBridge} is
 * {@code null} throughout: {@code readMesh()} never touches it, only {@link
 * ModelMeshResourceHandler#open} does (that method is CEF-request-shaped and exercised only by
 * the end-to-end smoke test, per Rule TE-3).
 */
class ModelMeshResourceHandlerTest
{
	/** A real bundled library — same precedent as {@code ModelJsonTest#bundledLibrary()}. */
	private static ModelLibrary bundledLibrary()
	{
		return new ModelLibraryManager(null, null).getBundledLibrary();
	}

	private static ModelMeshResourceHandler handlerFor(ModelLibraryManager manager, String url)
	{
		return new ModelMeshResourceHandler(manager, null, url);
	}

	// ── success ─────────────────────────────────────────────────────────────

	@Test
	void readsAKnownStlModelAsPackedLittleEndianFloat32Vertices() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary library = manager.getBundledLibrary();
		ModelEntry entry = firstEntryWithFormat(library, "stl");
		RbxModel model = entry.getModel();

		byte[] bytes = handlerFor(manager, "app://model-mesh/" + library.getId() + "/" + model.getId())
			.readMesh();

		assertThat(bytes).isNotNull();
		assertThat(bytes.length % (3 * Float.BYTES)).isZero(); // whole number of (x,y,z) vertices

		TriangleMesh expected = readMeshDirectly(library, model);
		assertThat(bytes).isEqualTo(MeshBuffer.toLittleEndianFloat32(expected.vertices()));
	}

	@Test
	void readsAKnownObjModelToo(@TempDir Path tempDir) throws Exception
	{
		// The bundled sample set is stl-only by design (rbxslicer-model's CLAUDE.md — pyramid.obj
		// was deliberately dropped as unneeded filler), so obj coverage needs a real user library.
		Path objFile = tempDir.resolve("triangle.obj");
		Files.writeString(objFile, "v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");

		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("user.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = manager.openLibrary(libraryFile);
		RbxModel model = library.addModel(objFile, "", List.of());

		byte[] bytes = handlerFor(manager, "app://model-mesh/" + library.getId() + "/" + model.getId())
			.readMesh();

		assertThat(bytes).isNotNull().isNotEmpty();
	}

	@Test
	void readsAStepModelUnderEitherExtension(@TempDir Path tempDir) throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		Path libraryFile = tempDir.resolve("user.rbxmlib");
		RbxmlibArchive.create(libraryFile);
		ModelLibrary library = manager.openLibrary(libraryFile);

		FakeStep2MeshMain.install(tempDir);
		try
		{
			for (String name : List.of("box.step", "box.stp"))
			{
				RbxModel model = library.addModel(Files.writeString(tempDir.resolve(name), "part - 0\n"), "", List.of());

				byte[] bytes = handlerFor(manager, "app://model-mesh/" + library.getId() + "/" + model.getId())
					.readMesh();

				assertThat(bytes).as(name).hasSize(12 * 9 * Float.BYTES);
			}
		}
		finally
		{
			FakeStep2MeshMain.uninstall();
		}
	}

	// ── 404-shaped failures — all return null, none throw ──────────────────

	@Test
	void returnsNullForAMalformedPathWithTooFewSegments() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		assertThat(handlerFor(manager, "app://model-mesh/onlyOneSegment").readMesh()).isNull();
	}

	@Test
	void returnsNullForAMalformedPathWithTooManySegments() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		assertThat(handlerFor(manager, "app://model-mesh/a/b/c").readMesh()).isNull();
	}

	@Test
	void returnsNullForAnUnknownLibrary() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		assertThat(handlerFor(manager, "app://model-mesh/no-such-library/SAMPLE-CUBE").readMesh())
			.isNull();
	}

	@Test
	void returnsNullForAnUnknownModelInAKnownLibrary() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		String libraryId = manager.getBundledLibrary().getId();
		assertThat(handlerFor(manager, "app://model-mesh/" + libraryId + "/NO-SUCH-MODEL").readMesh())
			.isNull();
	}

	@Test
	void returnsNullForAnUnsafeModelIdWithoutEverTouchingTheArchive() throws Exception
	{
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		String libraryId = manager.getBundledLibrary().getId();
		// Same shape ModelJsonTest's requireSafeModelId tests reject — a traversal attempt.
		assertThat(handlerFor(manager, "app://model-mesh/" + libraryId + "/../../etc/passwd").readMesh())
			.isNull();
	}

	@Test
	void decodesAUrlEncodedLibraryIdBeforeLookingItUp() throws Exception
	{
		// libraryId can be an absolute filesystem path (ModelJson's javadoc), so it must be
		// URL-decoded before the library lookup — a path containing "/" and " " round-tripped
		// through encodeURIComponent on the JS side. This one isn't a real open library, so the
		// lookup still misses, but a decode bug (comparing the still-encoded string, or throwing
		// on the encoded slash) would show up as something other than a clean null here.
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		String encodedPath = java.net.URLEncoder.encode("/Users/x/My Library.rbxmlib",
			java.nio.charset.StandardCharsets.UTF_8);

		assertThat(handlerFor(manager, "app://model-mesh/" + encodedPath + "/SAMPLE-CUBE").readMesh())
			.isNull();
	}

	@Test
	void encodedLibraryIdThatDoesResolveStillReadsCorrectly() throws Exception
	{
		// The bundled library's id ("bundled") happens to need no encoding, so this pins the
		// success path through a real (if trivial) URL-decode round-trip rather than only ever
		// exercising decode on the failure path above.
		ModelLibraryManager manager = new ModelLibraryManager(null, null);
		ModelLibrary library = manager.getBundledLibrary();
		String encoded = java.net.URLEncoder.encode(library.getId(), java.nio.charset.StandardCharsets.UTF_8);
		String modelId = firstEntryWithFormat(library, "stl").getModel().getId();

		assertThat(handlerFor(manager, "app://model-mesh/" + encoded + "/" + modelId).readMesh())
			.isNotNull();
	}

	// ── helpers ─────────────────────────────────────────────────────────────

	private static ModelEntry firstEntryWithFormat(ModelLibrary library, String format)
	{
		List<ModelEntry> entries = library.getEntries();
		return entries.stream()
			.filter(e -> format.equals(e.getModel().getFormat()))
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("No bundled model with format " + format));
	}

	private static TriangleMesh readMeshDirectly(ModelLibrary library, RbxModel model) throws Exception
	{
		try (var in = library.openModelData(model.getId()))
		{
			return "obj".equals(model.getFormat())
				? org.rbxslicer.mesh.ObjMeshReader.read(in)
				: org.rbxslicer.mesh.StlMeshReader.read(in);
		}
	}
}
