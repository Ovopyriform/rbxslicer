module org.rbxslicer.printer
{
	requires org.rbxslicer.material;
	requires transitive org.rbxslicer.printhead;
	requires javafx.graphics;
	requires javafx.controls;
	requires com.fazecast.jSerialComm;
	requires com.fasterxml.jackson.databind;
	requires java.prefs;
	requires org.apache.commons.lang3;
	requires org.apache.logging.log4j;
	requires org.apache.logging.log4j.core;

	exports org.rbxslicer.printer;
	exports org.rbxslicer.printer.manager;
	exports org.rbxslicer.printer.definition;
	exports org.rbxslicer.printer.state;
	exports org.rbxslicer.printer.virtual;
	exports org.rbxslicer.printer.network.discovery;
	exports org.rbxslicer.printer.protocol.exceptions;
	exports org.rbxslicer.printer.protocol.packet.tx;
	exports org.rbxslicer.printer.protocol.packet.rx;
	exports org.rbxslicer.printer.protocol.domain;

	opens org.rbxslicer.printer to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.manager to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.definition to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.protocol.json to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.network.discovery to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.protocol.packet.rx to com.fasterxml.jackson.databind;

	// javafx-maven-plugin launches the debug harness (org.rbxslicer.printer.debug.PrinterManagerTestApp)
	// reflectively via javafx.graphics' LauncherImpl; without this the module path build of
	// `mvn javafx:run` fails with IllegalAccessException regardless of the class being public.
	opens org.rbxslicer.printer.debug to javafx.graphics;
}
