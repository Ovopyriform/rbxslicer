package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Set the D-extruder filament diameter and extrusion multiplier.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SetDFilamentInfo}.
 */
public class SetDFilamentInfo extends RoboxTxPacket
{
	public SetDFilamentInfo()
	{
		super(TxPacketTypeEnum.SET_D_FILAMENT_INFO, false, false);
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
