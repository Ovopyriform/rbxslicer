module org.rbxslicer.mesh
{
	// IProject/IProjectModel/IProjectFactory/IModelLoader (the seams this module implements) and
	// RbxprojReader/RbxprojWriter/RbxprojFile live here. Not transitive: nothing in this module's
	// own public API exposes rbxslicer-project types beyond what implementing its interfaces
	// already requires readability for — a caller assembling MeshProjectFactory + StlModelLoader
	// already depends on rbxslicer-project directly for IProjectReader/RbxprojReader itself.
	requires org.rbxslicer.project;

	requires org.apache.logging.log4j;

	exports org.rbxslicer.mesh;
	exports org.rbxslicer.mesh.project;
}
