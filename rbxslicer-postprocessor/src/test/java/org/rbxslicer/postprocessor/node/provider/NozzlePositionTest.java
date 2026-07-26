package org.rbxslicer.postprocessor.node.provider;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Pins the two output-affecting quirks in {@link NozzlePosition} that the port keeps deliberately
 * for golden-diff fidelity — see {@code PORTING_LEDGER.md} Q-c, Q-g.
 */
class NozzlePositionTest
{
	@Test
	void quirkQc_renderHasNoMinimumFractionDigits()
	{
		NozzlePosition b = new NozzlePosition();

		b.setB(1.0);
		// Not "B1.00" — no minimum fraction digits are set, unlike Movement/Extrusion.
		assertThat(b.renderForOutput()).isEqualTo("B1");

		b.setB(0.5);
		assertThat(b.renderForOutput()).isEqualTo("B0.5");

		b.setB(1.0 / 3.0);
		assertThat(b.renderForOutput()).isEqualTo("B0.33");
	}

	@Test
	void quirkQg_copyDropsPartialOpen()
	{
		NozzlePosition b = new NozzlePosition();
		b.setB(0.5);
		b.setPartialOpen(true);

		NozzlePosition copy = b.copy();

		assertThat(copy.getB()).isEqualTo(0.5);
		assertThat(copy.isBSet()).isTrue();
		assertThat(copy.isPartialOpen()).isFalse();
	}

	@Test
	void deadbandSnapsSmallValuesToZero()
	{
		NozzlePosition b = new NozzlePosition();
		b.setB(0.005);
		assertThat(b.getB()).isEqualTo(0);
		b.setB(-1);
		assertThat(b.getB()).isEqualTo(0);
	}
}
