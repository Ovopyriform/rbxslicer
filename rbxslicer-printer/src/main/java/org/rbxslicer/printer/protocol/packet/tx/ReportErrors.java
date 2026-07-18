package org.rbxslicer.printer.protocol.packet.tx;

/**
 * Request the printer to report any outstanding firmware errors.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.ReportErrors}.
 */
public class ReportErrors extends RoboxTxPacket
{
	public ReportErrors()
	{
		super(TxPacketTypeEnum.REPORT_ERRORS, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		return false;
	}
}
