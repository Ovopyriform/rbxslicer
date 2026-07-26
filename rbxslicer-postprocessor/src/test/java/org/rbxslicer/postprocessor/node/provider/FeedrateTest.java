package org.rbxslicer.postprocessor.node.provider;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Pins the two output-affecting quirks in {@link Feedrate} that the port keeps deliberately for
 * golden-diff fidelity — see {@code PORTING_LEDGER.md} Q-b, Q-c.
 */
class FeedrateTest
{
	@Test
	void quirkQb_setFeedRateMmPerSecTruncatesTheDerivedMmPerMin()
	{
		Feedrate f = new Feedrate();

		// 10.999 mm/s * 60 = 659.94 mm/min, truncated to 659 by (int) cast.
		f.setFeedRate_mmPerSec(10.999);
		assertThat(f.getFeedRate_mmPerMin()).isEqualTo(659);

		// setFeedRate_mmPerMin keeps full double precision — no truncation.
		Feedrate g = new Feedrate();
		g.setFeedRate_mmPerMin(659.94);
		assertThat(g.getFeedRate_mmPerMin()).isEqualTo(659.94);
	}

	@Test
	void quirkQc_renderUsesRawDoubleNoFormatter()
	{
		Feedrate f = new Feedrate();
		f.setFeedRate_mmPerMin(1800);

		// Not a fixed-precision string like "F1800.00" — the raw double's toString shape.
		assertThat(f.renderForOutput()).isEqualTo("F1800.0");
	}
}
