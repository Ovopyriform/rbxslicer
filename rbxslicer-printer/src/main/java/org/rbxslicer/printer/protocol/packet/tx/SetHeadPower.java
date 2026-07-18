package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Turn the print head power relay on or off.
 *
 * <p>Firmware {@code COMMAND_SET_HEAD_POWER} (0xCA); not present in the legacy
 * {@code celtech.roboxbase.comms} library this module was adapted from.
 */
public class SetHeadPower extends RoboxTxPacket
{
	public SetHeadPower()
	{
		super(TxPacketTypeEnum.SET_HEAD_POWER, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/** Set the payload to turn head power on. */
	public void setOn()
	{
		this.setMessagePayload("1");
	}

	/** Set the payload to turn head power off. */
	public void setOff()
	{
		this.setMessagePayload("0");
	}
}
