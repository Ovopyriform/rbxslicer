module org.rbxslicer.model
{
	requires java.desktop;
	requires transitive com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// ModelLibraryManager persists the open library set + active selection via java.util.prefs
	// (PreferencesModelLibraryRegistryStore).
	requires java.prefs;

	// The .rbxmlib container is read/written via the NIO ZIP FileSystem provider
	// (java.util.zip's provider lives in this platform module, not java.base). Without this
	// requires, FileSystems.newFileSystem(Path, ...) throws ProviderNotFoundException under
	// JPMS — the classpath (unnamed-module) case gets it for free, but this module does not.
	requires jdk.zipfs;

	// DI — ModelLibraryManager is provided as a singleton via ModelInjectFactory, discovered
	// through the standard InjectExtension ServiceLoader hook.
	requires io.avaje.inject;

	exports org.rbxslicer.model;

	opens org.rbxslicer.model to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.model.ModelModule;
}
