module org.rbxslicer.project
{
	requires transitive com.fasterxml.jackson.databind;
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

	// RbxPrintProfile appears in IProject's public API (getProfiles/getSelectedProfile resolve
	// against it), so downstream consumers need readability to it too — same reasoning as the
	// printer requires above. Deliberately not requiring org.rbxslicer.postprocessor: printprofile
	// itself requires it non-transitively, and this module only needs printprofile's own
	// ProfileValidator (which is written to not need postprocessor types), not
	// PostProcessorSettingsAdapter.
	requires transitive org.rbxslicer.printprofile;

	// MaterialType is used directly (IProject.getRecommendedMaterials()). Already reachable
	// transitively via org.rbxslicer.printer -> org.rbxslicer.material, declared directly here
	// because the use is direct, not to add a second path.
	requires org.rbxslicer.material;

	// DI — ProjectManager and its collaborators are provided as container-managed singletons
	// via ProjectInjectFactory, discovered through the standard InjectExtension ServiceLoader
	// hook.
	requires io.avaje.inject;

	exports org.rbxslicer.project;
	exports org.rbxslicer.project.api;
	exports org.rbxslicer.project.data;
	exports org.rbxslicer.project.manager;

	opens org.rbxslicer.project.data to com.fasterxml.jackson.databind;
	opens org.rbxslicer.project.manager to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.project.ProjectModule;
}
