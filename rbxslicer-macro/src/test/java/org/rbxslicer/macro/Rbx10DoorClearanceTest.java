package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * {@code G37} drives the RBX10's bed to the front to open the door, which leaves it ~10mm too far
 * forward for the door to be closed again. The end-of-job macro ({@code after_print} and
 * {@code abort_print} both expand to {@code finish-abort_print}) therefore pulls the bed back 10mm
 * right after {@code G37}, relative so it doesn't depend on exactly where {@code G37} parks it. The
 * other printer types are untouched.
 */
class Rbx10DoorClearanceTest
{
	private static final String RETREAT = "G0 Y-10";

	private final MacroExpander expander = new MacroExpander(new MacroLibrary());

	@Test
	void everyEndOfJobVariantOnRbx10_pullsTheBedBackAfterUnlockingTheDoor()
	{
		for (String macro : new String[] { "after_print", "abort_print" })
			for (String head : new String[] { "RBX01-DM", "RBXDV-S1" })
				for (boolean safety : new boolean[] { true, false })
				{
					List<String> lines = expander.expand(macro, "RBX10", head, true, true, safety);
					String context = "macro=" + macro + " head=" + head + " safety=" + safety;

					int unlock = indexOfCommand(lines, "G37");
					int retreat = indexOfCommand(lines, RETREAT);
					int motorsOff = indexOfCommand(lines, "M84");

					assertThat(unlock).as(context + " has G37").isNotNegative();
					assertThat(retreat).as(context + " retreats after G37").isGreaterThan(unlock);
					assertThat(motorsOff).as(context + " retreats before motors off").isGreaterThan(retreat);
					assertThat(commandAt(lines, retreat - 1)).as(context + " retreat is relative").isEqualTo("G91");
					assertThat(commandAt(lines, retreat + 1)).as(context + " restores absolute").isEqualTo("G90");
				}
	}

	@Test
	void otherPrinterTypes_doNotMoveTheBedAfterUnlockingTheDoor()
	{
		// Guards the test above against passing for every printer type: only RBX10 gets the retreat.
		for (String printerType : new String[] { null, "RBX01" })
		{
			List<String> lines = expander.expand("after_print", printerType, "RBX01-DM", true, true, true);

			assertThat(indexOfCommand(lines, "G37")).as("printer=" + printerType).isNotNegative();
			assertThat(indexOfCommand(lines, RETREAT)).as("printer=" + printerType).isNegative();
		}
	}

	private static int indexOfCommand(List<String> lines, String command)
	{
		for (int i = 0; i < lines.size(); i++)
			if (commandAt(lines, i).equals(command) || commandAt(lines, i).startsWith(command + " "))
				return i;
		return -1;
	}

	/** The line with any trailing {@code ;comment} and surrounding whitespace removed. */
	private static String commandAt(List<String> lines, int index)
	{
		String line = lines.get(index);
		int comment = line.indexOf(';');
		return (comment < 0 ? line : line.substring(0, comment)).strip();
	}
}
