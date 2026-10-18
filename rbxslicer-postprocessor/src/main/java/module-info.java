module org.rbxslicer.postprocessor
{
	requires org.apache.logging.log4j;
	requires com.fasterxml.jackson.databind;

	exports org.rbxslicer.postprocessor;
	exports org.rbxslicer.postprocessor.geometry;
	exports org.rbxslicer.postprocessor.settings;
	exports org.rbxslicer.postprocessor.node;
	exports org.rbxslicer.postprocessor.node.provider;
	exports org.rbxslicer.postprocessor.node.iterator;
	exports org.rbxslicer.postprocessor.parse;
	exports org.rbxslicer.postprocessor.verify;
	exports org.rbxslicer.postprocessor.stats;
	exports org.rbxslicer.postprocessor.time;
}
