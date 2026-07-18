package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Send a GCode string for immediate execution by the printer.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SendGCodeRequest}.
 */
public class SendGCodeRequest extends RoboxTxPacket
{
	public SendGCodeRequest()
	{
		super(TxPacketTypeEnum.EXECUTE_GCODE, false, true);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}
}
