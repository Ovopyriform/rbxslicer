module org.rbxslicer.printhead {
	requires javafx.graphics;
	requires javafx.controls;
	requires com.fasterxml.jackson.databind;
	requires org.apache.logging.log4j;

	exports org.rbxslicer.printhead;

	opens org.rbxslicer.printhead to com.fasterxml.jackson.databind;

	// javafx.graphics' LauncherImpl reflectively constructs the Application
	// subclass — without
	// this, mvn javafx:run fails with IllegalAccessException even though debug/ is
	// deliberately
	// unexported to every other module.
	opens org.rbxslicer.printhead.debug to javafx.graphics;
}
