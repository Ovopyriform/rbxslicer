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
}
