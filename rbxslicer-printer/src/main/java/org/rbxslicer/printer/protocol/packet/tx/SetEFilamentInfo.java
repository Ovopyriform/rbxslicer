package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Set the E-extruder filament diameter and extrusion multiplier.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SetEFilamentInfo}.
 */
public class SetEFilamentInfo extends RoboxTxPacket
{
	public SetEFilamentInfo()
	{
		super(TxPacketTypeEnum.SET_E_FILAMENT_INFO, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param filamentDiameter   filament diameter in mm
	 * @param filamentMultiplier extrusion multiplier
	 */
	public void setFilamentInfo(double filamentDiameter, double filamentMultiplier)
	{
		StringBuilder payload = new StringBuilder();
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();
		payload.append(decimalFloatFormatter.format(filamentDiameter));
		payload.append(decimalFloatFormatter.format(filamentMultiplier));
		this.setMessagePayload(payload.toString());
	}
}
