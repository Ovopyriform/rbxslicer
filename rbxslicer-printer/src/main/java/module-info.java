module org.rbxslicer.printer
{
	requires transitive org.rbxslicer.material;
	requires transitive org.rbxslicer.printhead;
	requires java.desktop;
	requires com.fazecast.jSerialComm;
	requires com.jcraft.jsch;
	requires net.codecrete.usb;
	requires transitive com.fasterxml.jackson.databind;
	requires java.prefs;
	requires org.apache.commons.lang3;
	requires org.apache.logging.log4j;
	requires org.apache.logging.log4j.core;

	// DI — PrinterManager and its collaborators are provided as container-managed singletons
	// via PrinterInjectFactory, discovered through the standard InjectExtension ServiceLoader
	// hook. MaterialLibraryManager/PrintHeadLibraryManager beans arrive transitively from
	// org.rbxslicer.material/org.rbxslicer.printhead's own generated modules.
	requires io.avaje.inject;

	exports org.rbxslicer.printer;
	exports org.rbxslicer.printer.direct;
	exports org.rbxslicer.printer.manager;
	exports org.rbxslicer.printer.definition;
	exports org.rbxslicer.printer.state;
	exports org.rbxslicer.printer.virtual;
	exports org.rbxslicer.printer.network;
	exports org.rbxslicer.printer.network.discovery;
	exports org.rbxslicer.printer.protocol.exceptions;
	exports org.rbxslicer.printer.protocol.packet.tx;
	exports org.rbxslicer.printer.protocol.packet.rx;
	exports org.rbxslicer.printer.protocol.domain;
	exports org.rbxslicer.printer.protocol.json;

	opens org.rbxslicer.printer to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.manager to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.state to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.definition to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.protocol.json to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.network.discovery to com.fasterxml.jackson.databind;
	opens org.rbxslicer.printer.protocol.packet.rx to com.fasterxml.jackson.databind;

	provides io.avaje.inject.spi.InjectExtension with org.rbxslicer.printer.PrinterModule;
}
