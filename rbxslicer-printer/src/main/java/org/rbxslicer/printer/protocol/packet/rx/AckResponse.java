package org.rbxslicer.printer.protocol.packet.rx;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.apache.commons.lang3.builder.HashCodeBuilder;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * Generic acknowledgement response — carries zero or more firmware error flags.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.rx.AckResponse}.
 */
public class AckResponse extends RoboxRxPacket
{
	private List<FirmwareError> firmwareErrors = new ArrayList<>();

	public AckResponse()
	{
		super(RxPacketTypeEnum.ACK_WITH_ERRORS, false, false);
	}

	/**
	 * @return {@code true} if any firmware errors were set in this response
	 */
	@JsonIgnore
	public boolean isError()
	{
		return !firmwareErrors.isEmpty();
	}

	@Override
	public boolean populatePacket(byte[] byteData, float requiredFirmwareVersion)
	{
		setMessagePayloadBytes(byteData);
		int byteOffset = 1;

		for (; byteOffset < packetLength(requiredFirmwareVersion); byteOffset++)
		{
			if ((byteData[byteOffset] & 1) > 0)
			{
				FirmwareError error = FirmwareError.fromBytePosition(byteOffset - 1);
				firmwareErrors.add(error);
			}
		}

		return !isError();
	}

	@Override
	public int packetLength(float requiredFirmwareVersion)
	{
		if (requiredFirmwareVersion >= 741)
			return 65;
		else
			return 33;
	}

	public List<FirmwareError> getFirmwareErrors()
	{
		return firmwareErrors;
	}

	public void setFirmwareErrors(List<FirmwareError> firmwareErrors)
	{
		this.firmwareErrors = firmwareErrors;
	}

	@Override
	public String toString()
	{
		StringBuilder outputString = new StringBuilder();

		outputString.append("Report from printer - ");
		if (firmwareErrors.isEmpty())
		{
			outputString.append("No errors detected by printer");
		}
		else
		{
			for (FirmwareError error : firmwareErrors)
			{
				outputString.append(error.getErrorTitleKey());
				outputString.append("\n");
			}
			outputString.append(">>>>>>>>>>");
		}

		return outputString.toString();
	}

	@Override
	public int hashCode()
	{
		return new HashCodeBuilder(13, 33)
				.append(firmwareErrors)
				.toHashCode();
	}

	@Override
	public boolean equals(Object obj)
	{
		if (!(obj instanceof AckResponse))
			return false;
		if (obj == this)
			return true;

		AckResponse rhs = (AckResponse) obj;
		return new EqualsBuilder()
				.append(firmwareErrors, rhs.firmwareErrors)
				.isEquals();
	}
}
