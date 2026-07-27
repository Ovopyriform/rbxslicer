package org.rbxslicer.postprocessor.node;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Pins {@link MCodeNode}'s S/T presence-vs-value semantics (both {@code OutputVerifier} and
 * {@code NozzleHeaterScheduler}, M4, dispatch on {@code isSOnly}/{@code isSAndNumber}/
 * {@code isTOnly}/{@code isTAndNumber}). Fresh, not ported: the legacy suite that exercised this
 * shape was {@code RoboxGCodeParserTest}'s 6 M-code tests, but they drove a dead parser
 * ({@code RoboxGCodeParser} - zero {@code src/main} references, already confirmed dropped in
 * M2's ledger). The parser is dead; the semantics it was built to prove are not.
 */
class MCodeNodeTest
{
	@Test
	void sOnly_hasNoNumber()
	{
		MCodeNode node = new MCodeNode(104);
		node.setSOnly(true);

		assertThat(node.isSOnly()).isTrue();
		assertThat(node.isSAndNumber()).isFalse();
		assertThat(node.isTOnly()).isFalse();
		assertThat(node.isTAndNumber()).isFalse();
		assertThat(node.renderForOutput()).isEqualTo("M104 S");
	}

	@Test
	void sWithValue_isSAndNumberNotSOnly()
	{
		MCodeNode node = new MCodeNode(104);
		node.setSNumber(32);

		assertThat(node.isSOnly()).isFalse();
		assertThat(node.isSAndNumber()).isTrue();
		assertThat(node.getSNumber()).isEqualTo(32);
		assertThat(node.isTOnly()).isFalse();
		assertThat(node.isTAndNumber()).isFalse();
		assertThat(node.renderForOutput()).isEqualTo("M104 S32");
	}

	@Test
	void tOnly_hasNoNumber()
	{
		MCodeNode node = new MCodeNode(104);
		node.setTOnly(true);

		assertThat(node.isSOnly()).isFalse();
		assertThat(node.isSAndNumber()).isFalse();
		assertThat(node.isTOnly()).isTrue();
		assertThat(node.isTAndNumber()).isFalse();
		assertThat(node.renderForOutput()).isEqualTo("M104 T");
	}

	@Test
	void tWithValue_isTAndNumberNotTOnly()
	{
		MCodeNode node = new MCodeNode(104);
		node.setTNumber(32);

		assertThat(node.isSOnly()).isFalse();
		assertThat(node.isSAndNumber()).isFalse();
		assertThat(node.isTOnly()).isFalse();
		assertThat(node.isTAndNumber()).isTrue();
		assertThat(node.getTNumber()).isEqualTo(32);
		assertThat(node.renderForOutput()).isEqualTo("M104 T32");
	}

	@Test
	void sAndTBothWithValues()
	{
		MCodeNode node = new MCodeNode(104);
		node.setSNumber(13);
		node.setTNumber(32);

		assertThat(node.isSAndNumber()).isTrue();
		assertThat(node.getSNumber()).isEqualTo(13);
		assertThat(node.isTAndNumber()).isTrue();
		assertThat(node.getTNumber()).isEqualTo(32);
		assertThat(node.renderForOutput()).isEqualTo("M104 S13 T32");
	}

	@Test
	void sAndTBothPresentWithNoValue()
	{
		MCodeNode node = new MCodeNode(104);
		node.setSOnly(true);
		node.setTOnly(true);
		node.setCommentText("Go to nozzle temperature from loaded reel - don't wait");

		assertThat(node.isSOnly()).isTrue();
		assertThat(node.isSAndNumber()).isFalse();
		assertThat(node.isTOnly()).isTrue();
		assertThat(node.isTAndNumber()).isFalse();
		assertThat(node.renderForOutput()).startsWith("M104 S T;");
	}
}
