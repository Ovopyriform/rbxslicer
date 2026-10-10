package org.rbxslicer.printer.state;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Where the printer last reported its print head, in millimetres from the machine origin
 * ({@code StatusResponse}'s head X/Y/Z position). Not a commanded target — a reading.
 */
public record HeadPosition(float x, float y, float z)
{
	/** Placeholder before the first poll, and for state persisted before positions were carried. */
	public static final HeadPosition ORIGIN = new HeadPosition(0, 0, 0);

	@JsonCreator
	public HeadPosition(
			@JsonProperty("x") float x,
			@JsonProperty("y") float y,
			@JsonProperty("z") float z)
	{
		this.x = x;
		this.y = y;
		this.z = z;
	}
}
