package org.rbxslicer.printer.virtual;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.state.HeadPosition;

/** {@link VirtualMotion} — the head position a virtual printer reports after being sent gcode. */
class VirtualMotionTest
{
	private final VirtualMotion motion = new VirtualMotion();

	@Test
	void startsAtTheOrigin()
	{
		assertThat(motion.position()).isEqualTo(HeadPosition.ORIGIN);
	}

	@Test
	void aRelativeMove_addsToThePosition_andAbsoluteModeIsRestored()
	{
		assertThat(motion.apply("G91\nG0 X10\nG90\n")).isTrue();
		motion.apply("G91\nG0 X10\nG0 Y-5\nG90\n");

		// Y clamps at 0 rather than going negative
		assertThat(motion.position()).isEqualTo(new HeadPosition(20, 0, 0));

		// back in absolute mode, a bare G0 is a target, not a delta
		motion.apply("G0 X50");
		assertThat(motion.position().x()).isEqualTo(50f);
	}

	@Test
	void homingOneAxisLeavesTheOthers_andBareG28HomesAll()
	{
		motion.apply("G0 X100 Y80 Z40");

		motion.apply("G28 Y");
		assertThat(motion.position()).isEqualTo(new HeadPosition(100, 0, 40));

		motion.apply("G28");
		assertThat(motion.position()).isEqualTo(HeadPosition.ORIGIN);
	}

	@Test
	void positionsClampToTheTravel()
	{
		motion.apply("G0 X9999 Y9999 Z9999");

		assertThat(motion.position()).isEqualTo(
				new HeadPosition(VirtualMotion.DEFAULT_MAX_X, VirtualMotion.DEFAULT_MAX_Y, VirtualMotion.DEFAULT_MAX_Z));
	}

	@Test
	void positionsClampToTheGivenPrintVolume_notTheLargestRobox()
	{
		VirtualMotion robox = new VirtualMotion(210, 150, 100);

		robox.apply("G0 X250 Y250 Z250");

		assertThat(robox.position()).isEqualTo(new HeadPosition(210, 150, 100));
	}

	@Test
	void unrelatedGCodeCommentsAndCarriageReturnSeparatedMacroLinesAreHandled()
	{
		boolean moved = motion.apply("M104 S200\rT0\r; G0 X77\rG0 Z12 ;lift\r");

		assertThat(moved).isTrue();
		assertThat(motion.position()).isEqualTo(new HeadPosition(0, 0, 12));
		assertThat(motion.apply("M106")).isFalse();
	}
}
