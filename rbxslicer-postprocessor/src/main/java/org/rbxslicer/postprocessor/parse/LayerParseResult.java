package org.rbxslicer.postprocessor.parse;

import org.rbxslicer.postprocessor.node.LayerNode;

/**
 * The parsed layer plus the carry-over state for the next layer's {@link LayerParseState}.
 *
 * @param layer the parsed layer tree.
 * @param stateOut carry-over state to pass into the next layer's {@code parseLayer} call.
 */
public record LayerParseResult(LayerNode layer, LayerParseState stateOut)
{
}
