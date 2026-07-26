package org.rbxslicer.postprocessor.nozzle;

import org.rbxslicer.postprocessor.settings.NozzleSettings;

/**
 * One nozzle's live state during post-processing: its settings and its current B position.
 * Ported from the legacy {@code postprocessor.NozzleProxy}, dropping the dead
 * {@code NozzleState}/{@code isOpen}/{@code isClosed}/{@code openNozzleFully}/
 * {@code closeNozzleFully} surface — per {@code GCODE_POSTPROCESSING.md} §6, only
 * {@code currentPosition} and the nozzle settings are live in the {@code nouveau} pipeline; the
 * rest existed only for the legacy {@code PostProcessingBuffer}, which is not ported.
 */
public class NozzleProxy
{
	private int nozzleReferenceNumber = -1;
	private final NozzleSettings nozzleSettings;
	private double currentPosition = 0;

	public NozzleProxy(NozzleSettings nozzleSettings)
	{
		this.nozzleSettings = nozzleSettings;
	}

	public int getNozzleReferenceNumber()
	{
		return nozzleReferenceNumber;
	}

	public void setNozzleReferenceNumber(int nozzleReferenceNumber)
	{
		this.nozzleReferenceNumber = nozzleReferenceNumber;
	}

	public NozzleSettings getNozzleSettings()
	{
		return nozzleSettings;
	}

	public double getCurrentPosition()
	{
		return currentPosition;
	}

	public void setCurrentPosition(double currentPosition)
	{
		this.currentPosition = currentPosition;
	}
}
