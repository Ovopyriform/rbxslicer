module org.rbxslicer.mesh
{
	// IProject/IProjectModel appear directly in ProjectMeshLoader.loadAll's own public signature,
	// so downstream consumers need readability to them too.
	requires transitive org.rbxslicer.project;

	requires org.apache.logging.log4j;

	exports org.rbxslicer.mesh;
	exports org.rbxslicer.mesh.arrange;
}
