module org.rbxslicer.project
{
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// .rbxproj archives are read/written via the NIO ZIP FileSystem provider (java.util.zip's
	// provider lives in this platform module, not java.base). Without this requires,
	// FileSystems.newFileSystem(Path, ...) throws ProviderNotFoundException under JPMS — the
	// classpath (unnamed-module) case gets it for free, but this module does not.
	requires jdk.zipfs;

	exports org.rbxslicer.project;
	exports org.rbxslicer.project.api;
	exports org.rbxslicer.project.data;

	opens org.rbxslicer.project.data to com.fasterxml.jackson.databind;
}
