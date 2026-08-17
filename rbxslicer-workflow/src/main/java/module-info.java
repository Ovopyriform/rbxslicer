module org.rbxslicer.workflow
{
	requires java.desktop; // the Swing debug app (org.rbxslicer.workflow.debug) only

	requires org.apache.logging.log4j;

	// ProjectArchiveFacts reads placements.json/models/manifest.json/gcode/settings.json straight
	// out of the .rbxproj archive via the NIO ZIP FileSystem provider — same real risk
	// rbxslicer-project's own module-info flags: without this, FileSystems.newFileSystem throws
	// ProviderNotFoundException under JPMS.
	requires jdk.zipfs;

	// IProject/IProjectModel appear in SliceJob's public constructor — downstream consumers need
	// readability to them too.
	requires transitive org.rbxslicer.project;

	// RegisteredPrinter appears in PrintContext.fromRegisteredPrinter's public signature.
	requires transitive org.rbxslicer.printer;

	// RbxPrintProfile appears in SliceOutcome (the resolved profile actually used).
	requires transitive org.rbxslicer.printprofile;

	// RbxMaterial appears in PrintContext's public API.
	requires transitive org.rbxslicer.material;

	// RbxPrintHead appears in PrintContext's public API.
	requires transitive org.rbxslicer.printhead;

	// RoboxiserResult/PrintJobStatistics appear in SliceOutcome.
	requires transitive org.rbxslicer.postprocessor;

	// ArcusClient/SliceRequest/SliceResult appear in ISliceEngine's public method signature.
	requires transitive org.rbxslicer.curaengine;

	// MacroLibrary/MacroSourceAdapter are used only internally by PostProcessorFactory — not
	// exposed on this module's own public API, so not transitive.
	requires org.rbxslicer.macro;

	// TriangleMesh/MeshTransform/ProjectMeshLoader are used only internally while assembling a
	// SliceRequest's meshes — not exposed on this module's own public API, so not transitive.
	requires org.rbxslicer.mesh;

	exports org.rbxslicer.workflow;
	exports org.rbxslicer.workflow.settings;
	exports org.rbxslicer.workflow.postprocess;
	exports org.rbxslicer.workflow.project;
}
