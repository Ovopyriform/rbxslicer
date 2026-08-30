module org.rbxslicer.printhead {
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// DI — PrintHeadLibraryManager is provided as a singleton via PrintHeadInjectFactory,
	// discovered through the standard InjectExtension ServiceLoader hook.
	requires io.avaje.inject;

	exports org.rbxslicer.printhead;

	opens org.rbxslicer.printhead to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.printhead.PrintheadModule;
}
