package org.rbxslicer.printer.debug;

import org.rbxslicer.printer.network.discovery.ListPrintersResponse;
import org.rbxslicer.printer.network.discovery.RootBasicAuth;
import org.rbxslicer.printer.network.discovery.RootHttpClient;
import org.rbxslicer.printer.network.discovery.WhoAreYouResponse;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;
import org.rbxslicer.printer.protocol.packet.rx.RoboxRxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * CLI diagnostic — talks directly to a real Robox Root server and prints both the raw JSON
 * response and the decoded {@link RoboxRxPacket}, side by side. For when a parsed field looks
 * wrong and the question is "what did the printer actually send" rather than "what does our code
 * do with it" — bypassing every layer of {@code PrinterManager}/{@code RegisteredPrinter} so
 * nothing in our own connection/reconcile logic can mask or reshape the wire data.
 *
 * <p>Restricted to the same read-only {@link PrinterManagerTestApp#INFORMATIONAL_PACKET_TYPES}
 * allowlist the Swing debug app's Send Command panel uses — this talks to a real, possibly
 * production, printer, so it deliberately can't send anything that mutates printer state.
 *
 * <p>Usage: {@code java -cp <classpath> org.rbxslicer.printer.debug.RootProbe <address> <pin> [command]}
 * — {@code command} defaults to {@code READ_PRINTER_ID}. Run with no arguments to print the
 * allowlist. See {@code robox-printer-probe} skill for the classpath/build recipe.
 */
public final class RootProbe
{
	private RootProbe() {}

	public static void main(String[] args) throws Exception
	{
		if (args.length < 2 || args.length > 3)
		{
			System.err.println("Usage: RootProbe <address> <pin> [command]");
			System.err.println("Allowed (read-only) commands — defaults to READ_PRINTER_ID:");
			PrinterManagerTestApp.INFORMATIONAL_PACKET_TYPES.forEach(t -> System.err.println("  " + t));
			System.exit(1);
			return;
		}

		String address = args[0];
		String pin = args[1];
		TxPacketTypeEnum command = args.length == 3
				? TxPacketTypeEnum.valueOf(args[2])
				: TxPacketTypeEnum.READ_PRINTER_ID;

		if (!PrinterManagerTestApp.INFORMATIONAL_PACKET_TYPES.contains(command))
		{
			System.err.println("Refusing to send " + command + " — not in the read-only allowlist "
					+ "(it could write/mutate printer state). Allowed: "
					+ PrinterManagerTestApp.INFORMATIONAL_PACKET_TYPES);
			System.exit(1);
			return;
		}

		ObjectMapper mapper = new ObjectMapper();
		RootHttpClient http = new RootHttpClient(address, mapper);

		System.out.println("=== whoAreYou ===");
		WhoAreYouResponse who = http.whoAreYou();
		if (who == null)
		{
			System.err.println(address + " is not answering as a Root server on port 8080");
			System.exit(1);
			return;
		}
		System.out.println("name=" + who.getName() + " serverVersion=" + who.getServerVersion()
				+ " rootUUID=" + who.getRootUUID() + " printerColours=" + who.getPrinterColours());

		System.out.println("=== listPrinters ===");
		ListPrintersResponse list = http.listPrinters(pin);
		if (list == null || list.getPrinterIDs() == null || list.getPrinterIDs().isEmpty())
		{
			System.err.println("listPrinters returned no printers (or auth failed — check the PIN)");
			System.exit(1);
			return;
		}
		System.out.println("printerIDs=" + list.getPrinterIDs());
		String printerID = list.getPrinterIDs().get(0);

		String auth = RootBasicAuth.header(pin);

		System.out.println("=== connect ===");
		System.out.println("connect HTTP " + http.post("/api/" + printerID + "/printerControl/connect", auth));

		System.out.println("=== writeData(" + command + ") — raw JSON ===");
		CeltechCommandCodec codec = new CeltechCommandCodec(mapper);
		String txJson = codec.encode(RoboxTxPacketFactory.createPacket(command));
		String raw = http.postForBody("/api/" + printerID + "/printerControl/writeData", auth, txJson);
		System.out.println(raw);

		if (raw == null)
		{
			System.err.println("writeData returned null (non-2xx) — see debug log above");
			System.exit(1);
			return;
		}

		RoboxRxPacket rx = codec.decode(raw);
		System.out.println("=== decoded " + rx.getPacketType() + " ===");
		System.out.println(rx);
	}
}
