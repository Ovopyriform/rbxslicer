package org.rbxslicer.postprocessor.verify;

import org.rbxslicer.postprocessor.node.GCodeEventNode;

/**
 * One invariant violation found by {@link OutputVerifier}. Ported verbatim from the legacy
 * {@code verifier.VerifierResult}.
 */
public class VerifierResult
{
	public enum ResultType
	{
		EXTRUDE_NOT_FULLY_OPEN("Extrude without nozzle being fully open"),
		EXTRUDE_NO_HEAT("Extrude without heater");

		private final String description;

		ResultType(String description)
		{
			this.description = description;
		}

		public String getDescription()
		{
			return description;
		}
	}

	private final ResultType resultType;
	private final GCodeEventNode nodeInError;
	private final int layerNumber;
	private final int toolNumber;

	public VerifierResult(ResultType resultType, GCodeEventNode nodeInError, int layerNumber, int toolNumber)
	{
		this.resultType = resultType;
		this.nodeInError = nodeInError;
		this.layerNumber = layerNumber;
		this.toolNumber = toolNumber;
	}

	public ResultType getResultType()
	{
		return resultType;
	}

	public GCodeEventNode getNodeInError()
	{
		return nodeInError;
	}

	public int getLayerNumber()
	{
		return layerNumber;
	}

	public int getToolNumber()
	{
		return toolNumber;
	}
}
