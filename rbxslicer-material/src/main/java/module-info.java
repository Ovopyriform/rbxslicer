module org.rbxslicer.material {
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// PreferencesMaterialFavouritesStore persists per-user favourited material ids; a JDK
	// platform module, so no new Maven dependency. Stays in the already-exported
	// org.rbxslicer.material package to avoid a second exports clause — no new exports/opens
	// needed (bare strings, no Jackson).
	requires java.prefs;

	// DI — MaterialLibraryManager is provided as a singleton via MaterialInjectFactory,
	// discovered through the standard InjectExtension ServiceLoader hook.
	requires io.avaje.inject;

	exports org.rbxslicer.material;

	opens org.rbxslicer.material to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.material.MaterialModule;
}
