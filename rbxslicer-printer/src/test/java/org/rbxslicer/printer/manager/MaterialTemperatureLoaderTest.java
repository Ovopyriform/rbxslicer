package org.rbxslicer.printer.manager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.rbxslicer.printer.manager.PrintJobRequest.FilamentFit;
import org.rbxslicer.printer.manager.PrintJobRequest.MaterialTemperatures;
import org.rbxslicer.printer.protocol.packet.rx.AckResponse;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * A printer heats to the targets the firmware loaded from the reel EEPROM unless the host sends
 * different ones, so an edited library material only reaches a print if these are sent. Routing
 * (which extruder's material feeds which heater) mirrors the firmware's own reel loading
 * ({@code Robox-Firmware/src/heaters.c:738-806}); getting it backwards would heat the wrong nozzle
 * to the wrong material.
 */
class MaterialTemperatureLoaderTest
{
	private static final MaterialTemperatures PLA = new MaterialTemperatures(210, 215, 60, 65, 25);
	private static final MaterialTemperatures ABS = new MaterialTemperatures(250, 255, 110, 115, 40);

	private static final FilamentFit E_PLA = new FilamentFit(true, 1.75, PLA);
	private static final FilamentFit D_ABS = new FilamentFit(true, 1.75, ABS);
	private static final FilamentFit NO_TEMPS = new FilamentFit(true, 1.75);

	/** A printer reporting 1/2 (nozzle 0 normal/first layer), 3/4 (nozzle 1), 5/6 (bed), 7 (chamber). */
	private static PrinterState printerWith(HeadType headType, int nozzleMaxC)
	{
		HeaterState nozzle0 = heater(1, 2);
		HeaterState nozzle1 = heater(3, 4);
		HeaterState bed = heater(5, 6);
		PrinterState state = mock(PrinterState.class);
		when(state.getNozzle0()).thenReturn(nozzle0);
		when(state.getNozzle1()).thenReturn(nozzle1);
		when(state.getBed()).thenReturn(bed);
		when(state.getAmbientTargetTemperature()).thenReturn(7);

		HeadState headState = mock(HeadState.class);
		RbxPrintHead head = mock(RbxPrintHead.class);
		NozzleHeater nozzleHeater = mock(NozzleHeater.class);
		when(nozzleHeater.getMaximumTemperatureC()).thenReturn(nozzleMaxC);
		when(head.getType()).thenReturn(headType);
		when(head.getNozzleHeaters()).thenReturn(List.of(nozzleHeater, nozzleHeater));
		when(headState.getHead()).thenReturn(Optional.of(head));
		when(state.getHead()).thenReturn(headState);
		return state;
	}

	private static HeaterState heater(int target, int firstLayerTarget)
	{
		HeaterState heater = mock(HeaterState.class);
		when(heater.getTargetTemperature()).thenReturn(target);
		when(heater.getFirstLayerTargetTemperature()).thenReturn(firstLayerTarget);
		return heater;
	}

	/** The wire order: {@code SET_TEMPERATURES}' payload is nozzle0, nozzle0 first layer, nozzle1, nozzle1 first layer, bed, bed first layer, chamber. */
	private static String payload(double... targets)
	{
		FixedDecimalFloatFormat format = new FixedDecimalFloatFormat();
		StringBuilder expected = new StringBuilder();
		for (double target : targets)
			expected.append(format.format(target));
		return expected.toString();
	}

	private static RoboxTxPacket sentBy(PrinterCommsChannel channel)
	{
		ArgumentCaptor<RoboxTxPacket> packet = ArgumentCaptor.forClass(RoboxTxPacket.class);
		verify(channel).send(packet.capture());
		return packet.getValue();
	}

	private static PrinterCommsChannel ackingChannel()
	{
		PrinterCommsChannel channel = mock(PrinterCommsChannel.class);
		when(channel.send(any())).thenReturn(CompletableFuture.completedFuture(new AckResponse()));
		return channel;
	}

	@Test
	void singleMaterialHead_bothNozzlesAndTheBedTakeTheOneMaterial() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.SINGLE_MATERIAL_HEAD, 300), E_PLA, FilamentFit.ABSENT)
				.get();

		RoboxTxPacket packet = sentBy(channel);
		assertThat(packet.getPacketType()).isEqualTo(TxPacketTypeEnum.SET_TEMPERATURES);
		assertThat(packet.getMessagePayload()).isEqualTo(payload(210, 215, 210, 215, 60, 65, 25));
	}

	@Test
	void dualMaterialHead_nozzle0TakesExtruderD_nozzle1TakesExtruderE() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.DUAL_MATERIAL_HEAD, 300), E_PLA, D_ABS).get();

		// The plumbing is swapped on a dual head: nozzle 0 is fed by reel 1 (D), nozzle 1 by reel 0 (E).
		RoboxTxPacket packet = sentBy(channel);
		assertThat(packet.getMessagePayload().substring(0, 32)).isEqualTo(payload(250, 255, 210, 215));
	}

	@Test
	void twoMaterials_theSharedBedTakesTheHigher_andTheChamberFanTheLower() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.DUAL_MATERIAL_HEAD, 300), E_PLA, D_ABS).get();

		// ABS needs the hotter bed. The chamber is a fan setpoint (a cooler), so PLA's lower value wins:
		// the higher one would stop the fan cooling the PLA.
		assertThat(sentBy(channel).getMessagePayload().substring(32)).isEqualTo(payload(110, 115, 25));
	}

	@Test
	void theLowerChamberIsChosenWhicheverExtruderHoldsIt() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.DUAL_MATERIAL_HEAD, 300),
				new FilamentFit(true, 1.75, ABS), new FilamentFit(true, 1.75, PLA)).get();

		assertThat(sentBy(channel).getMessagePayload().substring(32)).isEqualTo(payload(110, 115, 25));
	}

	@Test
	void dualMaterialHead_withOnlyExtruderE_leavesNozzle0AtItsCurrentTargets() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.DUAL_MATERIAL_HEAD, 300), E_PLA, NO_TEMPS).get();

		assertThat(sentBy(channel).getMessagePayload()).isEqualTo(payload(1, 2, 210, 215, 60, 65, 25));
	}

	@Test
	void noMaterialTemperatures_sendsNothing_soTheReelsOwnTargetsStand() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		MaterialTemperatureLoader.load(channel, printerWith(HeadType.SINGLE_MATERIAL_HEAD, 300), NO_TEMPS, FilamentFit.ABSENT)
				.get();

		verify(channel, never()).send(any());
	}

	@Test
	void aNozzleTargetAboveTheHeadsMaximum_failsWithNothingSent() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();

		CompletableFuture<Void> result = MaterialTemperatureLoader.load(channel,
				printerWith(HeadType.SINGLE_MATERIAL_HEAD, 200), E_PLA, FilamentFit.ABSENT);

		assertThatThrownBy(result::get).hasCauseInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("maximum");
		verify(channel, never()).send(any());
	}

	@Test
	void aBedTargetAboveTheLimit_failsWithNothingSent() throws Exception
	{
		PrinterCommsChannel channel = ackingChannel();
		FilamentFit tooHotBed = new FilamentFit(true, 1.75, new MaterialTemperatures(210, 215, 160, 160, 25));

		CompletableFuture<Void> result = MaterialTemperatureLoader.load(channel,
				printerWith(HeadType.SINGLE_MATERIAL_HEAD, 300), tooHotBed, FilamentFit.ABSENT);

		assertThatThrownBy(result::get).hasCauseInstanceOf(IllegalArgumentException.class);
		verify(channel, never()).send(any());
	}

	@Test
	void aFirmwareErrorInTheAck_failsTheLoad() throws Exception
	{
		PrinterCommsChannel channel = mock(PrinterCommsChannel.class);
		AckResponse error = mock(AckResponse.class);
		when(error.isError()).thenReturn(true);
		when(channel.send(any())).thenReturn(CompletableFuture.completedFuture(error));

		CompletableFuture<Void> result = MaterialTemperatureLoader.load(channel,
				printerWith(HeadType.SINGLE_MATERIAL_HEAD, 300), E_PLA, FilamentFit.ABSENT);

		assertThatThrownBy(result::get).hasCauseInstanceOf(IllegalStateException.class)
				.hasMessageContaining("material temperatures");
	}
}
