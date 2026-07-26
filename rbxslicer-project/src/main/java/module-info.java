module org.rbxslicer.project
{
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	// .rbxproj archives are read/written via the NIO ZIP FileSystem provider (java.util.zip's
	// provider lives in this platform module, not java.base). Without this requires,
	// FileSystems.newFileSystem(Path, ...) throws ProviderNotFoundException under JPMS — the
	// classpath (unnamed-module) case gets it for free, but this module does not.
	requires jdk.zipfs;

	// ProjectManager persists its per-printer project registry via java.util.prefs.
	requires java.prefs;

	// ProjectManager scopes projects to RegisteredPrinter; its public methods take that type
	// directly, so downstream consumers need readability to it too.
	requires transitive org.rbxslicer.printer;

	// ObservableList/FilteredList for ProjectManager's project registry.
	requires javafx.base;

	exports org.rbxslicer.project;
	exports org.rbxslicer.project.api;
	exports org.rbxslicer.project.data;
	exports org.rbxslicer.project.manager;

	opens org.rbxslicer.project.data to com.fasterxml.jackson.databind;
	opens org.rbxslicer.project.manager to com.fasterxml.jackson.databind;
}
