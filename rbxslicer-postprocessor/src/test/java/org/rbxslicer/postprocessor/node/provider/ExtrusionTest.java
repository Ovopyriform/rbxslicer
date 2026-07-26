package org.rbxslicer.postprocessor.node.provider;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Pins the two output-affecting quirks in {@link Extrusion} that the port keeps deliberately for
 * golden-diff fidelity — see {@code PORTING_LEDGER.md} Q-a, Q-d.
 */
class ExtrusionTest
{
	@Test
	void quirkQa_settingExactlyZeroClearsTheSetFlag()
	{
		Extrusion e = new Extrusion();

		e.setE(5);
		assertThat(e.isEInUse()).isTrue();

		e.setE(0);
		assertThat(e.isEInUse()).isFalse();
		assertThat(e.renderForOutput()).isEmpty();

		e.setD(5);
		assertThat(e.isDInUse()).isTrue();

		e.setD(0);
		assertThat(e.isDInUse()).isFalse();
		assertThat(e.renderForOutput()).isEmpty();
	}

	@Test
	void quirkQd_renderOrdersDBeforeE()
	{
		Extrusion e = new Extrusion();
		e.setE(1.5);
		e.setD(2.5);

		assertThat(e.renderForOutput()).isEqualTo("D2.50000 E1.50000");
	}
}
