package org.rbxslicer.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Verifies {@link RbxModel} and {@link RbxmlibManifest} round-trip through JSON and that their
 * field names — a stable on-disk contract for {@code manifest.json} inside a {@code .rbxmlib}
 * archive — match what {@link RbxmlibArchive} writes. Uses a plain {@link ObjectMapper} directly
 * (rather than a production codec) since models are never serialized as standalone JSON files
 * outside the archive.
 */
class RbxModelJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static RbxModel sample()
	{
		return new RbxModel("SAMPLE-CUBE", "sample-cube.stl", "Sample Cube", "Bundled sample model.",
				List.of("Sample"), "stl", 1255L, "1970-01-01T00:00:00Z", null, null);
	}

	@Test
	void modelRoundTripsThroughJson() throws Exception
	{
		RbxModel original = sample();
		String json = MAPPER.writeValueAsString(original);
		RbxModel parsed = MAPPER.readValue(json, RbxModel.class);

		assertThat(parsed.getId()).isEqualTo(original.getId());
		assertThat(parsed.getOriginalFileName()).isEqualTo(original.getOriginalFileName());
		assertThat(parsed.getDisplayName()).isEqualTo(original.getDisplayName());
		assertThat(parsed.getDescription()).isEqualTo(original.getDescription());
		assertThat(parsed.getCategories()).isEqualTo(original.getCategories());
		assertThat(parsed.getFormat()).isEqualTo(original.getFormat());
		assertThat(parsed.getFileSizeBytes()).isEqualTo(original.getFileSizeBytes());
		assertThat(parsed.getDateAdded()).isEqualTo(original.getDateAdded());
		assertThat(parsed.getThumbnailPath()).isNull();
	}

	@Test
	void modelJsonFieldNamesMatchExpectedContract() throws Exception
	{
		String json = MAPPER.writeValueAsString(sample());

		assertThat(json).contains("\"id\"");
		assertThat(json).contains("\"originalFileName\"");
		assertThat(json).contains("\"displayName\"");
		assertThat(json).contains("\"description\"");
		assertThat(json).contains("\"categories\"");
		assertThat(json).contains("\"format\"");
		assertThat(json).contains("\"fileSizeBytes\"");
		assertThat(json).contains("\"dateAdded\"");
		assertThat(json).contains("\"thumbnailPath\"");
		assertThat(json).contains("\"companionFileName\"");
	}

	@Test
	void manifestRoundTripsThroughJson() throws Exception
	{
		RbxmlibManifest original = new RbxmlibManifest(1, List.of(sample()));
		String json = MAPPER.writeValueAsString(original);
		RbxmlibManifest parsed = MAPPER.readValue(json, RbxmlibManifest.class);

		assertThat(parsed.getVersion()).isEqualTo(1);
		assertThat(parsed.getModels()).hasSize(1);
		assertThat(parsed.getModels().get(0).getId()).isEqualTo("SAMPLE-CUBE");
	}
}
