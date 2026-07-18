package org.rbxslicer.printer.network.discovery;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Jackson POJO for the Robox Root {@code /api/discovery/listPrinters} HTTP response.
 *
 * <p>Each printer ID string has the form {@code "MODEL-EDITION-WEEKYEAR-PO-SERIAL-CHECK"},
 * e.g. {@code "RBX01-sm-1426-RBX-0001-C"}. Ported from
 * {@code celtech.roboxbase.comms.remote.clear.ListPrintersResponse}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ListPrintersResponse
{
	private List<String> printerIDs;

	// Jackson no-arg constructor
	public ListPrintersResponse() {}

	public ListPrintersResponse(@JsonProperty("printerIDs") List<String> printerIDs)
	{
		this.printerIDs = printerIDs;
	}

	@JsonProperty
	public List<String> getPrinterIDs() { return printerIDs; }
}
