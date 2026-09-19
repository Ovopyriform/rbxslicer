module org.rbxslicer.workflow
{
	requires java.desktop; // the Swing debug app (org.rbxslicer.workflow.debug) only

	requires org.apache.logging.log4j;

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

	// MacroExpander appears in PostProcessorFactory's public constructor (MacroSourceAdapter
	// itself stays internal).
	requires transitive org.rbxslicer.macro;

	// TriangleMesh appears in CuraSettingsAssembler.assemble/leafModelsInGcodeOrder's public
	// signatures (Map<IProjectModel, TriangleMesh>).
	requires transitive org.rbxslicer.mesh;

	// DI — SliceWorkflow and its collaborators are provided as container-managed singletons
	// via WorkflowInjectFactory, discovered through the standard InjectExtension ServiceLoader
	// hook.
	requires io.avaje.inject;
	requires static org.jspecify; // @Nullable on SliceWorkflow's optional-engine ctor params

	exports org.rbxslicer.workflow;
	exports org.rbxslicer.workflow.settings;
	exports org.rbxslicer.workflow.postprocess;
	exports org.rbxslicer.workflow.project;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.workflow.WorkflowModule;
}
