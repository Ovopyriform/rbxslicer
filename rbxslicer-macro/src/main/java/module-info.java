module org.rbxslicer.macro
{
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;
	requires org.rbxslicer.postprocessor;

	exports org.rbxslicer.macro;
	exports org.rbxslicer.macro.postprocessor;
}
