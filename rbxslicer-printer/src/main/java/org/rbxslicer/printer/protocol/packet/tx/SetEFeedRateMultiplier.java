package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.protocol.util.FixedDecimalFloatFormat;

/**
 * Set the E-extruder feed-rate multiplier.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SetEFeedRateMultiplier}.
 */
public class SetEFeedRateMultiplier extends RoboxTxPacket
{
	public SetEFeedRateMultiplier()
	{
		super(TxPacketTypeEnum.SET_E_FEED_RATE_MULTIPLIER, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param feedRateMultiplier multiplier value to send (8-char fixed-decimal format)
	 */
	public void setFeedRateMultiplier(double feedRateMultiplier)
	{
		StringBuilder payload = new StringBuilder();
		FixedDecimalFloatFormat decimalFloatFormatter = new FixedDecimalFloatFormat();
		payload.append(decimalFloatFormatter.format(feedRateMultiplier));
		this.setMessagePayload(payload.toString());
	}
}
