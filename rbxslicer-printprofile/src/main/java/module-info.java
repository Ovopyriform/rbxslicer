module org.rbxslicer.printprofile {
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;
	requires org.rbxslicer.printhead;
	requires transitive org.rbxslicer.postprocessor;

	exports org.rbxslicer.printprofile;
	exports org.rbxslicer.printprofile.curaengine;
	exports org.rbxslicer.printprofile.postprocessor;

	opens org.rbxslicer.printprofile to com.fasterxml.jackson.databind;
}
