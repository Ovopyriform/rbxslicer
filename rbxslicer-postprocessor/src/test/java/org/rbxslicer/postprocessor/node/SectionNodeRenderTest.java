package org.rbxslicer.postprocessor.node;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.provider.IRenderable;

/**
 * Pins <b>Q-e</b> across all eight section-designator node types: {@code renderForOutput()}
 * builds a comment-bearing {@code StringBuilder} internally but returns the bare designator
 * constant, discarding it — section comments never reach output. Kept deliberately for
 * golden-diff fidelity; see {@code PORTING_LEDGER.md} Q-e.
 */
class SectionNodeRenderTest
{
	@Test
	void quirkQe_commentIsDiscardedOnEveryDesignatedSectionType()
	{
		assertCommentDiscarded(new FillSectionNode(), FillSectionNode.designator);
		assertCommentDiscarded(new SkinSectionNode(), SkinSectionNode.designator);
		assertCommentDiscarded(new SkirtSectionNode(), SkirtSectionNode.designator);
		assertCommentDiscarded(new SupportSectionNode(), SupportSectionNode.designator);
		assertCommentDiscarded(new SupportInterfaceSectionNode(), SupportInterfaceSectionNode.designator);
		assertCommentDiscarded(new OuterPerimeterSectionNode(), OuterPerimeterSectionNode.designator);
		assertCommentDiscarded(new InnerPerimeterSectionNode(), InnerPerimeterSectionNode.designator);
	}

	@Test
	void orphanSectionHasNoDesignatorAndIgnoresCommentToo()
	{
		OrphanSectionNode node = new OrphanSectionNode();
		node.setCommentText("should not appear");

		assertThat(node.renderForOutput()).isEqualTo(";Orphan section");
	}

	private void assertCommentDiscarded(SectionNode node, String designator)
	{
		node.setCommentText("a comment that should never reach output");

		String rendered = ((IRenderable) node).renderForOutput();

		assertThat(rendered).isEqualTo(designator);
		assertThat(rendered).doesNotContain("should never reach output");
	}
}
