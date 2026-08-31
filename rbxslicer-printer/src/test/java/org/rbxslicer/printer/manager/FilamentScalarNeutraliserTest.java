package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.SetDFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetDFilamentInfo;
import org.rbxslicer.printer.protocol.packet.tx.SetEFeedRateMultiplier;
import org.rbxslicer.printer.protocol.packet.tx.SetEFilamentInfo;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Unit tests for {@link FilamentScalarNeutraliser} — see that class's javadoc for why firmware's
 * live filament/feed-rate scalars must be reset to 1.0 before a job streams now that
 * {@code rbxslicer-workflow} bakes a material's real scalars into the gcode itself.
 */
class FilamentScalarNeutraliserTest
{
	private ExecutorService executor;

	@AfterEach
	void tearDown()
	{
		if (executor != null)
			executor.shutdownNow();
	}

	@Test
	void dualMaterialHead_sendsFourPacketsAllNeutral() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(mock(RoboxRxPacket.class));
		PrinterCommsChannel channel = newChannel(conn);

		FilamentScalarNeutraliser.neutralise(channel, 1.75, true, 2.85, true).get(2, TimeUnit.SECONDS);

		ArgumentCaptor<RoboxTxPacket> sent = ArgumentCaptor.forClass(RoboxTxPacket.class);
		verify(conn, times(4)).send(sent.capture());
		List<RoboxTxPacket> packets = sent.getAllValues();

		assertThat(packets).hasOnlyElementsOfTypes(SetEFilamentInfo.class, SetEFeedRateMultiplier.class,
				SetDFilamentInfo.class, SetDFeedRateMultiplier.class);
	}

	@Test
	void singleMaterialHead_sendsOnlyTheTwoEPackets() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(mock(RoboxRxPacket.class));
		PrinterCommsChannel channel = newChannel(conn);

		FilamentScalarNeutraliser.neutralise(channel, 1.75, true, -1, false).get(2, TimeUnit.SECONDS);

		ArgumentCaptor<RoboxTxPacket> sent = ArgumentCaptor.forClass(RoboxTxPacket.class);
		verify(conn, times(2)).send(sent.capture());
		assertThat(sent.getAllValues()).hasOnlyElementsOfTypes(SetEFilamentInfo.class, SetEFeedRateMultiplier.class);
	}

	@Test
	void neitherExtruderFitted_sendsNothing() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		PrinterCommsChannel channel = newChannel(conn);

		FilamentScalarNeutraliser.neutralise(channel, -1, false, -1, false).get(2, TimeUnit.SECONDS);

		verifyNoMoreInteractions(conn);
	}

	@Test
	void filamentInfoPacketsCarryTheRealDiameterButANeutralMultiplier() throws Exception
	{
		IPrinterConnection conn = mock(IPrinterConnection.class);
		when(conn.send(any())).thenReturn(mock(RoboxRxPacket.class));
		PrinterCommsChannel channel = newChannel(conn);

		FilamentScalarNeutraliser.neutralise(channel, 1.75, true, 2.85, true).get(2, TimeUnit.SECONDS);

		ArgumentCaptor<RoboxTxPacket> sent = ArgumentCaptor.forClass(RoboxTxPacket.class);
		verify(conn, times(4)).send(sent.capture());

		SetEFilamentInfo eInfo = (SetEFilamentInfo) sent.getAllValues().stream()
				.filter(SetEFilamentInfo.class::isInstance).findFirst().orElseThrow();
		SetDFilamentInfo dInfo = (SetDFilamentInfo) sent.getAllValues().stream()
				.filter(SetDFilamentInfo.class::isInstance).findFirst().orElseThrow();

		// SetXFilamentInfo has no accessors back to what setFilamentInfo() encoded — assert via the
		// wire payload it built (diameter then multiplier, each a fixed-decimal field), the only
		// externally observable evidence of what was sent. Built with the same formatter production
		// uses so the comparison isn't hostage to its exact padding/precision rules.
		FixedDecimalFloatFormat fmt = new FixedDecimalFloatFormat();
		assertThat(eInfo.getMessagePayload()).isEqualTo(fmt.format(1.75) + fmt.format(1.0));
		assertThat(dInfo.getMessagePayload()).isEqualTo(fmt.format(2.85) + fmt.format(1.0));
	}

	private PrinterCommsChannel newChannel(IPrinterConnection conn)
	{
		executor = Executors.newSingleThreadExecutor();
		return new PrinterCommsChannel(conn, executor);
	}
}
