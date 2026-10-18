package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** {@link SlicePreviewResourceHandler#bufferName}: only the toolpath buffers are served. */
class SlicePreviewResourceHandlerTest
{
	@Test
	void servesTheExtrusionTravelAndTimelineBuffersIgnoringTheCacheBustingQuery()
	{
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/extrusions?rev=2026-10-17T10%3A00%3A00Z"))
				.isEqualTo("extrusions");
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/travels")).isEqualTo("travels");
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/timeline?rev=1")).isEqualTo("timeline");
	}

	@Test
	void rejectsAnythingElse()
	{
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/")).isNull();
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/gcode")).isNull();
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/extrusions/../project.json")).isNull();
		assertThat(SlicePreviewResourceHandler.bufferName("app://slice-preview/gcode%2Foutput.gcode")).isNull();
	}
}
