package org.rbxslicer.printer.state;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacketFactory;
import org.rbxslicer.printer.protocol.packet.rx.StatusResponse;

/**
 * Covers {@link PrinterState#isIdle()} against a real idle {@code STATUS_RESPONSE} — a printer
 * with a NUL-padded (not empty-string) print-job-ID field used to be reported as "printing"
 * because {@code StatusResponse} carried the raw padded field straight through.
 */
class PrinterStateTest
{
	private static StatusResponse decodeIdleStatus() throws Exception
	{
		// Same 300-byte, '0'-filled STATUS_RESPONSE fixture RoboxRxPacketFactoryTest uses, with
		// the print-job-ID field (offset 1..17) overwritten with NULs — the real idle encoding.
		byte[] data = new byte[300];
		data[0] = (byte) 0xE1;
		for (int i = 1; i < data.length; i++)
			data[i] = '0';
		for (int i = 1; i <= 16; i++)
			data[i] = 0x00;

		return (StatusResponse) RoboxRxPacketFactory.createPacket(
				data, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
	}

	@Test
	void fromStatusResponse_nulPaddedJobId_isIdle() throws Exception
	{
		StatusResponse status = decodeIdleStatus();

		PrinterState state = PrinterState.fromStatusResponse(
				status, HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1));

		assertThat(state.isIdle()).isTrue();
	}

	@Test
	void fromStatusResponse_carriesTheFilamentSwitchesThrough() throws Exception
	{
		StatusResponse status = decodeIdleStatus();

		PrinterState state = PrinterState.fromStatusResponse(
				status, HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1));

		assertThat(state.isFilament1Loaded()).isEqualTo(status.isFilament1SwitchStatus());
		assertThat(state.isFilament2Loaded()).isEqualTo(status.isFilament2SwitchStatus());
	}

	private static PrinterState state(boolean e, boolean d, boolean switch1, boolean switch2)
	{
		PrinterState u = PrinterState.UNKNOWN;
		return new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), e, d, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"", 0, false, false, false, switch1, switch2);
	}

	@Test
	void isFilamentLoaded_needsTheExtruderFittedAndItsOwnSwitchClosed()
	{
		// extruder 0 (E) reads switch 1, extruder 1 (D) reads switch 2 — not each other's
		assertThat(state(true, true, true, false).isFilamentLoaded(0)).isTrue();
		assertThat(state(true, true, true, false).isFilamentLoaded(1)).isFalse();
		assertThat(state(true, true, false, true).isFilamentLoaded(0)).isFalse();
		assertThat(state(true, true, false, true).isFilamentLoaded(1)).isTrue();

		// a closed switch with no extruder fitted is not loaded
		assertThat(state(false, true, true, true).isFilamentLoaded(0)).isFalse();
		assertThat(state(true, false, true, true).isFilamentLoaded(1)).isFalse();
	}

	@Test
	void isFilamentLoaded_forAnUnknownExtruder_isFalse()
	{
		assertThat(state(true, true, true, true).isFilamentLoaded(2)).isFalse();
		assertThat(state(true, true, true, true).isFilamentLoaded(-1)).isFalse();
	}

	@Test
	void fromStatusResponse_carriesTheReportedHeadPosition_andItSurvivesTheWithCopies()
	{
		StatusResponse status = new StatusResponse();
		status.setHeadXPosition(12.5f);
		status.setHeadYPosition(3f);
		status.setHeadZPosition(40f);

		PrinterState state = PrinterState.fromStatusResponse(status, HeadState.ABSENT,
				org.rbxslicer.printer.state.ReelState.absent(0), org.rbxslicer.printer.state.ReelState.absent(1));

		assertThat(state.getHeadPosition()).isEqualTo(new HeadPosition(12.5f, 3f, 40f));
		assertThat(state.withHead(HeadState.ABSENT).getHeadPosition()).isEqualTo(state.getHeadPosition());
	}

	@Test
	void stateJsonWrittenBeforePositionsExisted_loadsWithTheHeadAtTheOrigin() throws Exception
	{
		var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
		var json = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(PrinterState.UNKNOWN);
		json.remove("headPosition");
		json.remove("idle"); // derived getter, not a creator property

		PrinterState loaded = mapper.treeToValue(json, PrinterState.class);

		assertThat(loaded.getHeadPosition()).isEqualTo(HeadPosition.ORIGIN);
	}
}
