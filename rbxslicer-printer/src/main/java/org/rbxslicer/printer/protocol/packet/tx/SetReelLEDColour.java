package org.rbxslicer.printer.protocol.packet.tx;

import org.rbxslicer.printer.ColourHex;

/**
 * Set the reel LED RGB colour.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.tx.SetReelLEDColour}.
 */
public class SetReelLEDColour extends RoboxTxPacket
{
	public SetReelLEDColour()
	{
		super(TxPacketTypeEnum.SET_REEL_LED_COLOUR, false, false);
	}

	@Override
	public boolean populatePacket(byte[] byteData)
	{
		setMessagePayloadBytes(byteData);
		return false;
	}

	/**
	 * @param colourString 6-character hex RGB colour string (e.g. {@code "FF0080"}), no {@code #}
	 * @throws IllegalArgumentException if {@code colourString} isn't exactly six hex digits
	 */
	public void setLEDColour(String colourString)
	{
		StringBuffer payload = new StringBuffer();
		payload.append(ColourHex.requireBare(colourString));
		this.setMessagePayload(payload.toString());
	}
}
