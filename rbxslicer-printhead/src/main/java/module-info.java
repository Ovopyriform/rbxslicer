module org.rbxslicer.printhead {
	requires java.desktop;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	exports org.rbxslicer.printhead;

	opens org.rbxslicer.printhead to com.fasterxml.jackson.databind;
}
