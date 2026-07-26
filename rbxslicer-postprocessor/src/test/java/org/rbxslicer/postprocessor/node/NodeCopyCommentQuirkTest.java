package org.rbxslicer.postprocessor.node;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Pins <b>Q-f</b>: {@code copy()} on {@link ExtrusionNode} and {@link TravelNode} does
 * {@code setCommentText(getCommentText())}, round-tripping the already-<em>rendered</em> comment
 * form (which already carries a leading {@code ;}) rather than the raw text — so each successive
 * copy accumulates another leading {@code ;}. Kept deliberately for golden-diff fidelity; a
 * {@code copyClose} chain that copies the same node repeatedly will produce {@code ;;;}-prefixed
 * comments in real output. See {@code PORTING_LEDGER.md} Q-f.
 */
class NodeCopyCommentQuirkTest
{
	@Test
	void quirkQf_extrusionNodeCopyAccumulatesLeadingSemicolons()
	{
		ExtrusionNode original = new ExtrusionNode();
		original.setCommentText("note");
		assertThat(original.getRawCommentText()).isEqualTo("note");
		assertThat(original.getCommentText()).isEqualTo(";note");

		ExtrusionNode copy1 = original.copy();
		// The raw text is now the PREVIOUS rendered form, not "note".
		assertThat(copy1.getRawCommentText()).isEqualTo(";note");
		assertThat(copy1.getCommentText()).isEqualTo(";;note");

		ExtrusionNode copy2 = copy1.copy();
		assertThat(copy2.getRawCommentText()).isEqualTo(";;note");
		assertThat(copy2.getCommentText()).isEqualTo(";;;note");
	}

	@Test
	void quirkQf_travelNodeCopyAccumulatesLeadingSemicolonsToo()
	{
		TravelNode original = new TravelNode();
		original.setCommentText("note");

		TravelNode copy1 = original.copy();
		assertThat(copy1.getRawCommentText()).isEqualTo(";note");

		TravelNode copy2 = copy1.copy();
		assertThat(copy2.getRawCommentText()).isEqualTo(";;note");
	}
}
