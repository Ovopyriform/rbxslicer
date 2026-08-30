module org.rbxslicer.material {
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// DI — MaterialLibraryManager is provided as a singleton via MaterialInjectFactory,
	// discovered through the standard InjectExtension ServiceLoader hook.
	requires io.avaje.inject;

	exports org.rbxslicer.material;

	opens org.rbxslicer.material to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.material.MaterialModule;
}
