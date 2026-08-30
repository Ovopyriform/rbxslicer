module org.rbxslicer.macro
{
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;
	requires org.rbxslicer.postprocessor;

	// DI — MacroLibrary/MacroExpander are provided as singletons via plain @Singleton
	// annotations, discovered through the standard InjectExtension ServiceLoader hook.
	requires io.avaje.inject;

	exports org.rbxslicer.macro;
	exports org.rbxslicer.macro.postprocessor;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.macro.MacroModule;
}
