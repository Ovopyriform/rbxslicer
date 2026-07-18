package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Pause or resume the current print job.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.PausePrint}.
 */
public class PausePrint extends RoboxTxPacket
{
	public PausePrint()
	{
		super(TxPacketTypeEnum.PAUSE_RESUME_PRINT, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/** Set the payload to pause the print. */
	public void setPause()
	{
		this.setMessagePayload("1");
	}

	/** Set the payload to resume the print. */
	public void setResume()
	{
		this.setMessagePayload("0");
	}
}
