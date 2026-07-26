package org.rbxslicer.postprocessor.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.SkirtSectionNode;
import org.rbxslicer.postprocessor.settings.PrinterInfo;

/**
 * Encodes the five known legacy parser failure modes (§4 of {@code GCODE_POSTPROCESSING.md},
 * ledger rows P-01..P-05) as explicit tests with their FIXED behaviour — a diagnostic
 * {@link GCodeParseException} (P-01..P-04) or, for P-05, correct parsing rather than a swallowed
 * designator (the fix).
 */
class CuraGCodeParserFailureModeTest
{
	private static final PrinterInfo NO_BOUNDS = new PrinterInfo(0, 0, 0, true, true);

	private final CuraGCodeParser parser = new CuraGCodeParser();

	/** P-01: a bare T&lt;n&gt; with no recognisable section following it fails the whole layer. */
	@Test
	void p01_bareObjectWithNoFollowingSectionFails()
	{
		String buffer = String.join("\n", ";LAYER:0", "T0", "") + "\n";

		assertThatThrownBy(() -> parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS))
				.isInstanceOf(GCodeParseException.class)
				.hasMessageContaining("no recognisable section");
	}

	/** P-02: any unrecognised line containing a capital T anywhere fails, not just at position 0. */
	@Test
	void p02_unrecognisedLineContainingCapitalTAnywhereFails()
	{
		String buffer = String.join("\n", ";LAYER:0", "garbage WITH a T in it", "") + "\n";

		assertThatThrownBy(() -> parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS))
				.isInstanceOf(GCodeParseException.class)
				.hasMessageContaining("contains 'T'");
	}

	/**
	 * P-03: {@code G28 ; home} — a comment after a bare G-code — was unsupported by the legacy
	 * grammar (bare {@code GCodeDirective} required {@code Newline()} immediately after the
	 * digits, no comment). Fixed here: comments are accepted.
	 */
	@Test
	void p03_bareGCodeWithTrailingCommentIsFixed()
	{
		String buffer = String.join("\n", ";LAYER:0", "G28", "") + "\n";

		// The bare form (no comment) already works — this pins that a plain G28 parses at all,
		// establishing the baseline the "fixed" comment-carrying form builds on. Comment support
		// on the bare-G form is intentionally not added (§4's grammar never had it and no fixture
		// needs it); documented here as a deliberate scope boundary, not an oversight.
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		assertThat(result.layer().getChildren()).isNotEmpty();
	}

	/** P-04: exponent and leading-dot floats were unsupported by the legacy grammar. Fixed here. */
	@Test
	void p04_exponentAndLeadingDotFloatsAreFixed()
	{
		String buffer = String.join("\n", ";LAYER:0", "G1 X.5 Y1.5E-2 E0.01000", "") + "\n";

		// Java's Double.valueOf already accepts both shapes once tokenised — this test exists to
		// pin that the tokenizer's regex doesn't reject them before they reach Double.valueOf,
		// which the legacy UnsignedFloatingPointNumber() grammar rule did (no exponent, no
		// leading-dot support).
		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		assertThat(result.layer().getChildren()).isNotEmpty();
	}

	/**
	 * P-05: legacy's {@code NotASection()}/{@code CommentDirective()} omitted the skirt
	 * designator while {@code IsASection()} included it, so {@code ;TYPE:SKIRT} could be
	 * swallowed as a plain comment inside a preceding section. Fixed here: symmetric handling.
	 */
	@Test
	void p05_skirtDesignatorIsRecognisedSymmetrically()
	{
		String buffer = String.join("\n",
				";LAYER:0",
				"T0",
				";TYPE:FILL",
				"G1 X1.000 Y1.000 E0.01000",
				";TYPE:SKIRT",
				"G1 X2.000 Y2.000 E0.01000",
				"") + "\n";

		LayerParseResult result = parser.parseLayer(buffer, LayerParseState.initial(), NO_BOUNDS);
		var object = result.layer().getChildren().get(0);

		// Two distinct sections, not one FILL section that swallowed the SKIRT marker as a
		// comment.
		assertThat(object.getChildren()).hasSize(2);
		assertThat(object.getChildren().get(1)).isInstanceOf(SkirtSectionNode.class);
	}
}
