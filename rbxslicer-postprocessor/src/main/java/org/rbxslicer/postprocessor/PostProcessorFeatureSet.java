package org.rbxslicer.postprocessor;

import java.util.ArrayList;
import java.util.List;

/**
 * The set of {@link PostProcessorFeature}s enabled for one post-processing run. Ported verbatim
 * from the legacy {@code nouveau.PostProcessorFeatureSet}.
 */
public class PostProcessorFeatureSet
{
	private final List<PostProcessorFeature> featureSet = new ArrayList<>();

	public void enableFeature(PostProcessorFeature feature)
	{
		featureSet.add(feature);
	}

	public void disableFeature(PostProcessorFeature feature)
	{
		featureSet.remove(feature);
	}

	public boolean isEnabled(PostProcessorFeature feature)
	{
		return featureSet.contains(feature);
	}
}
