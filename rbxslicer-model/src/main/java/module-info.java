module org.rbxslicer.model
{
	requires javafx.graphics;
	requires javafx.controls;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// The .rbxmlib container is read/written via the NIO ZIP FileSystem provider
	// (java.util.zip's provider lives in this platform module, not java.base). Without this
	// requires, FileSystems.newFileSystem(Path, ...) throws ProviderNotFoundException under
	// JPMS — the classpath (unnamed-module) case gets it for free, but this module does not.
	requires jdk.zipfs;

	exports org.rbxslicer.model;

	opens org.rbxslicer.model to com.fasterxml.jackson.databind;

	// javafx.graphics' LauncherImpl reflectively constructs the Application subclass — without
	// this, mvn javafx:run fails with IllegalAccessException even though debug/ is deliberately
	// unexported to every other module.
	opens org.rbxslicer.model.debug to javafx.graphics;
}
