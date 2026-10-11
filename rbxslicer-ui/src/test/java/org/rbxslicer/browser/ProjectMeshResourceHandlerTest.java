package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@link ProjectMeshResourceHandler#entryPath}: only plain files directly under {@code models/}. */
class ProjectMeshResourceHandlerTest
{
	@Test
	void acceptsAStoredModelAndDecodesIt()
	{
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/models%2Fab12cd34-my%20part.stl"))
				.isEqualTo("models/ab12cd34-my part.stl");
	}

	@Test
	void rejectsTraversalAndOtherArchiveEntries()
	{
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/models%2F..%2Fproject.json")).isNull();
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/project.json")).isNull();
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/models%2Fa%2Fb.stl")).isNull();
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/models%2F")).isNull();
		assertThat(ProjectMeshResourceHandler.entryPath("app://project-mesh/")).isNull();
	}
}
