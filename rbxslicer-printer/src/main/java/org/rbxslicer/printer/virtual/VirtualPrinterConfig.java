package org.rbxslicer.printer.virtual;

import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printhead.RbxPrintHead;

/**
 * Describes a virtual printer to bring up: which hardware model it presents as, and which
 * material (if any) is loaded on each reel.
 *
 * <p>Immutable. Handed to {@link VirtualPrinterState} to seed the held state, and to
 * {@link org.rbxslicer.printer.manager.PrinterManager#connectVirtual} to build the
 * {@code DiscoveredPrinter} the printer registers under.
 */
public final class VirtualPrinterConfig
{
	private final String model;
	private final String serialNumber;
	private final String friendlyName;
	private final String colourHex;
	private final RbxPrintHead head;
	private final RbxMaterial reel0;
	private final RbxMaterial reel1;

	/**
	 * @param model        printer model code, e.g. {@code "RBX01"} — matched against
	 *                     {@link org.rbxslicer.printer.definition.PrinterDefinitionLibrary}
	 * @param serialNumber synthetic serial number for this virtual printer; must be unique among
	 *                     tracked printers (used as the {@code PrinterManager} identity)
	 * @param friendlyName display name shown in the UI
	 * @param colourHex    RRGGBB display colour
	 * @param head         print head reported as attached, or {@code null} if no head is attached
	 * @param reel0        material loaded on reel 0, or {@code null} if reel 0 is empty
	 * @param reel1        material loaded on reel 1, or {@code null} if reel 1 is empty
	 */
	public VirtualPrinterConfig(String model, String serialNumber, String friendlyName, String colourHex,
			RbxPrintHead head, RbxMaterial reel0, RbxMaterial reel1)
	{
		this.model = model;
		this.serialNumber = serialNumber;
		this.friendlyName = friendlyName;
		this.colourHex = colourHex;
		this.head = head;
		this.reel0 = reel0;
		this.reel1 = reel1;
	}

	/** @return a copy of this config with {@code newHead} (or no head, if {@code null}) attached */
	public VirtualPrinterConfig withHead(RbxPrintHead newHead)
	{
		return new VirtualPrinterConfig(model, serialNumber, friendlyName, colourHex, newHead, reel0, reel1);
	}

	/**
	 * @param reelNumber 0 or 1
	 * @param material   material to load on that reel, or {@code null} to empty it
	 * @return a copy of this config with that reel replaced
	 * @throws IllegalArgumentException if {@code reelNumber} is not 0 or 1
	 */
	public VirtualPrinterConfig withReel(int reelNumber, RbxMaterial material)
	{
		if (reelNumber != 0 && reelNumber != 1)
			throw new IllegalArgumentException("reelNumber must be 0 or 1: " + reelNumber);
		return new VirtualPrinterConfig(model, serialNumber, friendlyName, colourHex, head,
				reelNumber == 0 ? material : reel0, reelNumber == 1 ? material : reel1);
	}

	public String getModel() { return model; }
	public String getSerialNumber() { return serialNumber; }
	public String getFriendlyName() { return friendlyName; }
	public String getColourHex() { return colourHex; }
	public RbxPrintHead getHead() { return head; }
	public RbxMaterial getReel0() { return reel0; }
	public RbxMaterial getReel1() { return reel1; }

	@Override
	public String toString()
	{
		return "VirtualPrinterConfig{"
				+ "model='" + model + '\''
				+ ", serialNumber='" + serialNumber + '\''
				+ ", friendlyName='" + friendlyName + '\''
				+ ", head=" + (head != null ? head.getId() : "none")
				+ ", reel0=" + (reel0 != null ? reel0.getId() : "none")
				+ ", reel1=" + (reel1 != null ? reel1.getId() : "none")
				+ '}';
	}
}
