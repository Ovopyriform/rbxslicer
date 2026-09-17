package org.rbxslicer.printer.protocol.packet.rx;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.protocol.domain.PauseStatus;

/**
 * Covers the print-job-ID normalisation and {@link PauseStatus} rendering fixed after a real
 * printer's idle {@code STATUS_RESPONSE} showed a blank job ID and {@code "Pause status: null"}
 * in {@code PrinterManagerTestApp}'s transcript.
 */
class StatusResponseTest
{
	/**
	 * Builds the same 300-byte, {@code '0'}-filled {@code STATUS_RESPONSE} fixture
	 * {@code RoboxRxPacketFactoryTest} uses, with the 16-byte print-job-ID field (offset 1..17)
	 * overwritten with the given bytes.
	 */
	private static StatusResponse decodeWithJobIdField(byte fill) throws Exception
	{
		byte[] data = new byte[300];
		data[0] = (byte) 0xE1;
		for (int i = 1; i < data.length; i++)
			data[i] = '0';
		for (int i = 1; i <= 16; i++)
			data[i] = fill;

		return (StatusResponse) RoboxRxPacketFactory.createPacket(
				data, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
	}

	private static StatusResponse decodeWithJobId(String jobId) throws Exception
	{
		byte[] data = new byte[300];
		data[0] = (byte) 0xE1;
		for (int i = 1; i < data.length; i++)
			data[i] = '0';
		byte[] jobIdBytes = jobId.getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(jobIdBytes, 0, data, 1, jobIdBytes.length);

		return (StatusResponse) RoboxRxPacketFactory.createPacket(
				data, RoboxRxPacketFactory.USE_LATEST_FIRMWARE_VERSION);
	}

	@Test
	void populatePacket_nulFilledJobIdField_normalisesToEmptyString() throws Exception
	{
		StatusResponse status = decodeWithJobIdField((byte) 0x00);

		assertThat(status.getRunningPrintJobID()).isEmpty();
	}

	@Test
	void populatePacket_spaceFilledJobIdField_normalisesToEmptyString() throws Exception
	{
		StatusResponse status = decodeWithJobIdField((byte) ' ');

		assertThat(status.getRunningPrintJobID()).isEmpty();
	}

	@Test
	void populatePacket_realJobId_survivesUntouched() throws Exception
	{
		StatusResponse status = decodeWithJobId("ABCDEF0123456789");

		assertThat(status.getRunningPrintJobID()).isEqualTo("ABCDEF0123456789");
	}

	@Test
	void setRunningPrintJobID_nulFilledValue_normalisesToEmptyString()
	{
		StatusResponse status = new StatusResponse();

		status.setRunningPrintJobID("\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0");

		assertThat(status.getRunningPrintJobID()).isEmpty();
	}

	@Test
	void setRunningPrintJobID_realValue_survivesUntouched()
	{
		StatusResponse status = new StatusResponse();

		status.setRunningPrintJobID("ABCDEF0123456789");

		assertThat(status.getRunningPrintJobID()).isEqualTo("ABCDEF0123456789");
	}

	@Test
	void pauseStatus_notPaused_stringValueIsEnumNameNotNull()
	{
		assertThat(String.valueOf(PauseStatus.NOT_PAUSED)).isEqualTo("NOT_PAUSED");
	}
}
