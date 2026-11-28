package org.rbxslicer.postprocessor.time;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OutputTimeReplayTest
{
	private static final String SUPPRESSED = "; Suppressed Tool Node -T start 1.0 T finish 2.0 ; Tool Node duration: 1.0";

	@Test
	void aRedundantToolSelectIsNotAStop()
	{
		assertThat(new OutputTimeReplay().accept(SUPPRESSED).isWait()).isFalse();
	}

	@Test
	void aToolChangeFusedIntoAMovementIsChargedOnce()
	{
		OutputTimeReplay replay = new OutputTimeReplay();
		replay.accept("T1 F12000.0 X109.145 Y73.313");
		// the layer boundary can fall between the movement and its tool node
		replay.accept(";LAYER:1 height:0.500");

		assertThat(replay.accept(SUPPRESSED).kind()).isEqualTo(OutputTimeReplay.Kind.TOOL_CHANGE);
		assertThat(replay.accept(SUPPRESSED).kind()).isEqualTo(OutputTimeReplay.Kind.NONE);
	}
}
