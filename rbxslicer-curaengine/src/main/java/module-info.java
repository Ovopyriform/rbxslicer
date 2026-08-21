module org.rbxslicer.curaengine
{
	requires org.apache.logging.log4j;
	requires org.apache.logging.log4j.core;
	requires transitive com.google.protobuf;

	exports org.rbxslicer.curaengine;
	exports org.rbxslicer.curaengine.arcus;
	// Generated from Cura.proto (see the protobuf-maven-plugin execution in pom.xml) — exported
	// because SliceResult exposes Cura.PrintTimeMaterialEstimates directly rather than wrapping
	// it, so module-path consumers need to read this package too.
	exports cura.proto;
}
