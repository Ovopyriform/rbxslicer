package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Set nozzle, bed, and ambient temperature targets.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SetTemperatures}.
 */
public class SetTemperatures extends RoboxTxPacket
{
	public SetTemperatures()
	{
		super(TxPacketTypeEnum.SET_TEMPERATURES, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param nozzle0FirstLayerTarget nozzle 0 first-layer target °C
	 * @param nozzle0Target           nozzle 0 normal target °C
	 * @param nozzle1FirstLayerTarget nozzle 1 first-layer target °C
	 * @param nozzle1Target           nozzle 1 normal target °C
	 * @param bedFirstLayerTarget     bed first-layer target °C
	 * @param bedTarget               bed normal target °C
	 * @param ambientTarget           ambient target °C
	 */
	public void setTemperatures(double nozzle0FirstLayerTarget, double nozzle0Target,
			double nozzle1FirstLayerTarget, double nozzle1Target,
			double bedFirstLayerTarget, double bedTarget, double ambientTarget)
	{
		StringBuilder payload = new StringBuilder();
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();

		payload.append(decimalFloatFormatter.format(nozzle0Target));
		payload.append(decimalFloatFormatter.format(nozzle0FirstLayerTarget));
		payload.append(decimalFloatFormatter.format(nozzle1Target));
		payload.append(decimalFloatFormatter.format(nozzle1FirstLayerTarget));
		payload.append(decimalFloatFormatter.format(bedTarget));
		payload.append(decimalFloatFormatter.format(bedFirstLayerTarget));
		payload.append(decimalFloatFormatter.format(ambientTarget));

		this.setMessagePayload(payload.toString());
	}
}
