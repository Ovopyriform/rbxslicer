package org.rbxslicer.printer.debug;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PreferencesRegisteredPrinterStore;
import org.rbxslicer.printer.manager.PrinterConnectionFactory;
import org.rbxslicer.printer.manager.PrinterManager;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.manager.RegisteredPrinterStore;
import org.rbxslicer.printer.network.NetworkPrinterDiscoveryService;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.PreferencesRegisteredServerStore;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServerStore;
import org.rbxslicer.printer.network.discovery.ServerDiscoveryService;
import org.rbxslicer.printer.network.discovery.ServerManager;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacket;
import org.rbxslicer.printer.protocol.packet.tx.RoboxTxPacketFactory;
import org.rbxslicer.printer.protocol.packet.tx.TxPacketTypeEnum;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Debug / manual test harness for {@link PrinterManager} and {@link ServerManager}.
 *
 * <p>Not for production use. Launches with {@code mvn exec:exec} from the
 * {@code rbxslicer-printer} directory.
 *
 * <h3>Layout (top to bottom)</h3>
 * <ol>
 *   <li><b>Root servers</b> — discovered Roots (broadcast, unauthenticated) | registered Roots.</li>
 *   <li><b>Printers</b> — discovered network printers (polled from connected Roots) + USB auto-connected | all registered printers.</li>
 *   <li><b>Command</b> — send a read-only command to the selected printer and view the transcript.</li>
 *   <li><b>Log</b> — live Log4j2 output from background threads.</li>
 * </ol>
 *
 * <p>All manager callbacks (discovery ticks, status/state changes) may arrive on a background
 * thread; every UI mutation here is explicitly hopped onto the Swing event thread via
 * {@link SwingUtilities#invokeLater}.
 */
public class PrinterManagerTestApp
{
	/**
	 * Read/query/report packet types offered in the debug send combo — all parameterless, so the
	 * factory alone produces a sendable packet. Excludes action/write commands.
	 *
	 * <p>Note: network-connected printers serialise via {@code CeltechCommandCodec}, which today
	 * only maps {@code QUERY_FIRMWARE_VERSION} and {@code READ_PRINTER_ID}; sending any other type
	 * to a NETWORK printer will surface as an {@code ERROR:} transcript line.
	 */
	private static final List<TxPacketTypeEnum> INFORMATIONAL_PACKET_TYPES = List.of(
			TxPacketTypeEnum.STATUS_REQUEST,
			TxPacketTypeEnum.QUERY_FIRMWARE_VERSION,
			TxPacketTypeEnum.READ_PRINTER_ID,
			TxPacketTypeEnum.READ_HEAD_EEPROM,
			TxPacketTypeEnum.READ_REEL_0_EEPROM,
			TxPacketTypeEnum.READ_REEL_1_EEPROM,
			TxPacketTypeEnum.LIST_FILES,
			TxPacketTypeEnum.READ_SEND_FILE_REPORT,
			TxPacketTypeEnum.READ_HOURS_COUNTER,
			TxPacketTypeEnum.READ_DEBUG_DATA,
			TxPacketTypeEnum.REPORT_ERRORS);

	private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

	private ServerManager rootManager;
	private ServerDiscoveryService rootDiscoveryService;

	private PrinterConnectionFactory factory;
	private PrinterManager printerManager;
	private PrinterDefinitionLibrary printerDefinitions;
	private MaterialLibraryManager materialLibrary;
	private PrintHeadLibraryManager printHeadLibrary;
	private NetworkPrinterDiscoveryService networkPrinterDiscoveryService;

	private UiLogAppender logAppender;
	private JTextArea logArea;

	private final DefaultListModel<DiscoveredServer> discoveredRootsModel = new DefaultListModel<>();
	private final DefaultListModel<RegisteredServer> registeredRootsModel = new DefaultListModel<>();
	private final DefaultListModel<DiscoveredPrinter> discoveredNetworkPrintersModel = new DefaultListModel<>();
	private final DefaultListModel<RegisteredPrinter> registeredPrintersModel = new DefaultListModel<>();

	private JList<DiscoveredServer> discoveredRootsList;
	private JList<RegisteredServer> registeredRootsList;
	private JList<DiscoveredPrinter> discoveredPrintersList;
	private JList<RegisteredPrinter> registeredPrintersList;

	// -------------------------------------------------------------------------
	// Application lifecycle
	// -------------------------------------------------------------------------

	private void start(JFrame frame)
	{
		logArea = buildLogArea();
		logAppender = UiLogAppender.install(line -> appendLog(logArea, line));

		// Single shared mapper — ObjectMapper is thread-safe and heavyweight; every subsystem
		// below is given the same instance rather than each allocating its own.
		ObjectMapper objectMapper = new ObjectMapper();

		// Root subsystem
		RegisteredServerStore serverStore = new PreferencesRegisteredServerStore(objectMapper);
		rootManager = new ServerManager(objectMapper, serverStore);

		rootDiscoveryService = new ServerDiscoveryService(objectMapper);
		rootDiscoveryService.setOnResult(this::refreshDiscoveredRoots);
		rootManager.addChangeListener(() -> SwingUtilities.invokeLater(() ->
		{
			refreshRegisteredRoots();
			refreshDiscoveredRootsFromModel();
			refreshDiscoveredPrintersFromModel();
		}));

		// Printer subsystem — connection holds live RegisteredServer ref; no PIN lookup needed
		factory = new PrinterConnectionFactory();

		printerDefinitions = new PrinterDefinitionLibrary();
		materialLibrary = new MaterialLibraryManager(null);
		printHeadLibrary = new PrintHeadLibraryManager(null);

		RegisteredPrinterStore printerStore = new PreferencesRegisteredPrinterStore(objectMapper);
		printerManager = new PrinterManager(new UsbPrinterMonitor(objectMapper), factory, printerDefinitions,
				printHeadLibrary, materialLibrary, printerStore);

		// Cascade Root lifecycle events to network printers
		rootManager.setOnRootConnected(printerManager::reconnectPrintersFromServer);
		rootManager.setOnRootDisconnected(printerManager::disconnectPrintersFromServer);
		rootManager.setOnRootForgotten(printerManager::forgetPrintersFromServer);

		// Restore printers/servers persisted by a previous session, before start() begins
		// USB monitoring / heartbeats / discovery. Roots first so a network printer's owning Root
		// (if already reconnected — e.g. same tick, unlikely but not order-dependent either way) is
		// available; both restore as DISCONNECTED and are picked up by the usual machinery.
		rootManager.restore(serverStore.load());
		printerManager.restore(printerStore.load());

		networkPrinterDiscoveryService =
				new NetworkPrinterDiscoveryService(rootManager::connectedTargets, objectMapper);
		networkPrinterDiscoveryService.setOnResult(this::refreshDiscoveredNetworkPrinters);

		// When connected printers change, re-filter the discovered list
		printerManager.addChangeListener(() -> SwingUtilities.invokeLater(() ->
		{
			refreshRegisteredPrinters();
			refreshDiscoveredPrintersFromModel();
		}));

		frame.setTitle("PrinterManager — debug");
		frame.setContentPane(buildRoot(logArea));
		frame.setPreferredSize(new Dimension(1100, 800));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.addWindowListener(new java.awt.event.WindowAdapter()
		{
			@Override
			public void windowClosing(java.awt.event.WindowEvent e)
			{
				stop();
			}
		});
		frame.setVisible(true);

		rootManager.start();
		rootDiscoveryService.start();
		printerManager.start();
		networkPrinterDiscoveryService.start();
	}

	private void stop()
	{
		rootDiscoveryService.cancel();
		rootManager.stop();
		networkPrinterDiscoveryService.cancel();
		printerManager.stop();
		logAppender.uninstall();
	}

	public static void main(String[] args)
	{
		SwingUtilities.invokeLater(() ->
		{
			JFrame frame = new JFrame();
			frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
			new PrinterManagerTestApp().start(frame);
		});
	}

	// -------------------------------------------------------------------------
	// UI construction
	// -------------------------------------------------------------------------

	private JPanel buildRoot(JTextArea logArea)
	{
		registeredPrintersList = new JList<>(registeredPrintersModel);
		registeredPrintersList.setCellRenderer(new RegisteredPrinterRenderer());

		JSplitPane bottomSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
				buildCommandPanel(registeredPrintersList), buildLogPanel(logArea));
		bottomSplit.setResizeWeight(0.5);

		JSplitPane midSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
				buildPrintersRow(registeredPrintersList), bottomSplit);
		midSplit.setResizeWeight(0.34);

		JSplitPane topSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, buildRootsRow(), midSplit);
		topSplit.setResizeWeight(0.25);

		JPanel root = new JPanel(new BorderLayout());
		root.add(topSplit, BorderLayout.CENTER);
		return root;
	}

	// --- Roots row ---

	private JPanel buildRootsRow()
	{
		JPanel row = new JPanel(new java.awt.GridLayout(1, 2, 12, 0));
		row.add(buildDiscoveredRootsPanel());
		row.add(buildRegisteredRootsPanel());
		row.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 12, 4, 12));
		return row;
	}

	private JPanel buildDiscoveredRootsPanel()
	{
		JLabel heading = sectionHeading("Discovered Root Servers");

		discoveredRootsList = new JList<>(discoveredRootsModel);
		discoveredRootsList.setCellRenderer(PrinterManagerTestApp.<DiscoveredServer>labelRenderer(item ->
				item.getName() + "  @" + item.getServerAddress() + "  v" + item.getServerVersion()
						+ "  [" + item.getPrinterCount() + " printer(s)]"));

		JTextField pinField = new JTextField("0000", 6);

		JButton connectBtn = new JButton("Connect");
		connectBtn.setEnabled(false);

		discoveredRootsList.addListSelectionListener(e ->
				connectBtn.setEnabled(discoveredRootsList.getSelectedValue() != null));

		connectBtn.addActionListener(e ->
		{
			DiscoveredServer sel = discoveredRootsList.getSelectedValue();
			if (sel != null)
				rootManager.connectRoot(sel, pinField.getText());
		});

		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
		controls.add(new JLabel("PIN:"));
		controls.add(pinField);
		controls.add(connectBtn);

		return verticalPanel(heading, new JScrollPane(discoveredRootsList), controls);
	}

	private JPanel buildRegisteredRootsPanel()
	{
		JLabel heading = sectionHeading("Registered Root Servers");

		registeredRootsList = new JList<>(registeredRootsModel);
		registeredRootsList.setCellRenderer(PrinterManagerTestApp.<RegisteredServer>labelRenderer(item ->
				item.getDiscoveredRoot().getName() + "  @" + item.getDiscoveredRoot().getServerAddress()
						+ "  —  " + item.getStatus()));

		JButton disconnectBtn = new JButton("Disconnect");
		JButton forgetBtn = new JButton("Forget");
		disconnectBtn.setEnabled(false);
		forgetBtn.setEnabled(false);

		registeredRootsList.addListSelectionListener(e ->
		{
			boolean hasSel = registeredRootsList.getSelectedValue() != null;
			disconnectBtn.setEnabled(hasSel);
			forgetBtn.setEnabled(hasSel);
		});

		disconnectBtn.addActionListener(e ->
		{
			RegisteredServer sel = registeredRootsList.getSelectedValue();
			if (sel != null)
				rootManager.disconnect(sel);
		});

		forgetBtn.addActionListener(e ->
		{
			RegisteredServer sel = registeredRootsList.getSelectedValue();
			if (sel != null)
				rootManager.forgetRoot(sel);
		});

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(disconnectBtn);
		buttons.add(forgetBtn);

		return verticalPanel(heading, new JScrollPane(registeredRootsList), buttons);
	}

	// --- Printers row ---

	private JPanel buildPrintersRow(JList<RegisteredPrinter> registeredPrintersList)
	{
		JPanel row = new JPanel(new java.awt.GridLayout(1, 2, 12, 0));
		row.add(buildDiscoveredPrintersPanel());
		row.add(buildRegisteredPrintersPanel(registeredPrintersList));
		row.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 12, 4, 12));
		return row;
	}

	private JPanel buildDiscoveredPrintersPanel()
	{
		JLabel heading = sectionHeading("Discovered Network Printers");

		discoveredPrintersList = new JList<>(discoveredNetworkPrintersModel);
		discoveredPrintersList.setCellRenderer(PrinterManagerTestApp.<DiscoveredPrinter>labelRenderer(item ->
				item.getFriendlyName() + "  @" + item.getServerAddress()
						+ "  [" + item.getSerialNumber() + "]"));

		JButton connectBtn = new JButton("Connect");
		connectBtn.setEnabled(false);

		discoveredPrintersList.addListSelectionListener(e ->
				connectBtn.setEnabled(discoveredPrintersList.getSelectedValue() != null));

		connectBtn.addActionListener(e ->
		{
			DiscoveredPrinter sel = discoveredPrintersList.getSelectedValue();
			if (sel != null)
			{
				RegisteredServer via = rootManager.connectedRootForAddress(sel.getServerAddress());
				printerManager.connectNetwork(sel, via);
			}
		});

		return verticalPanel(heading, new JScrollPane(discoveredPrintersList), connectBtn);
	}

	private JPanel buildRegisteredPrintersPanel(JList<RegisteredPrinter> list)
	{
		JLabel heading = sectionHeading("Registered Printers");

		JButton addVirtualBtn = new JButton("Add Virtual Printer…");
		JButton showStateBtn = new JButton("Show State…");
		JButton disconnectBtn = new JButton("Disconnect");
		JButton forgetBtn = new JButton("Forget (network/virtual)");
		showStateBtn.setEnabled(false);
		disconnectBtn.setEnabled(false);
		forgetBtn.setEnabled(false);

		list.addListSelectionListener(e ->
		{
			RegisteredPrinter sel = list.getSelectedValue();
			boolean hasSel = sel != null;
			showStateBtn.setEnabled(hasSel);
			disconnectBtn.setEnabled(hasSel && sel.getType() != ConnectionType.VIRTUAL);
			forgetBtn.setEnabled(hasSel
					&& (sel.getType() == ConnectionType.NETWORK || sel.getType() == ConnectionType.VIRTUAL));
		});

		addVirtualBtn.addActionListener(e -> showAddVirtualPrinterDialog(SwingUtilities.getWindowAncestor(list)));

		showStateBtn.addActionListener(e ->
		{
			RegisteredPrinter sel = list.getSelectedValue();
			if (sel != null)
				showStatusDialog(sel, SwingUtilities.getWindowAncestor(list));
		});

		disconnectBtn.addActionListener(e ->
		{
			RegisteredPrinter sel = list.getSelectedValue();
			if (sel != null)
				printerManager.disconnect(sel);
		});

		forgetBtn.addActionListener(e ->
		{
			RegisteredPrinter sel = list.getSelectedValue();
			if (sel == null)
				return;
			if (sel.getType() == ConnectionType.VIRTUAL)
				printerManager.forgetVirtual(sel);
			else
				printerManager.forgetNetwork(sel);
		});

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(addVirtualBtn);
		buttons.add(showStateBtn);
		buttons.add(disconnectBtn);
		buttons.add(forgetBtn);

		return verticalPanel(heading, new JScrollPane(list), buttons);
	}

	/** Dialog to pick a model + reel materials and add a virtual printer via {@link PrinterManager#connectVirtual}. */
	private void showAddVirtualPrinterDialog(java.awt.Window owner)
	{
		JComboBox<RbxPrinter> modelCombo = new JComboBox<>(
				new DefaultComboBoxModel<>(new java.util.Vector<>(printerDefinitions.getAll())));
		modelCombo.setRenderer(PrinterManagerTestApp.<RbxPrinter>comboRenderer(p -> p == null ? "" : p.getName() + " (" + p.getId() + ")"));
		if (modelCombo.getItemCount() > 0)
			modelCombo.setSelectedIndex(0);

		// First entry is a null "(none)" choice — an empty reel.
		java.util.Vector<RbxMaterial> materialChoices = new java.util.Vector<>();
		materialChoices.add(null);
		materialChoices.addAll(materialLibrary.getMaterials());
		DefaultListCellRenderer materialRenderer = PrinterManagerTestApp.<RbxMaterial>comboRenderer(m -> m == null ? "(none)" : m.getName());

		JComboBox<RbxMaterial> reel0Combo = new JComboBox<>(new DefaultComboBoxModel<>(materialChoices));
		reel0Combo.setRenderer(materialRenderer);
		reel0Combo.setSelectedIndex(0);

		JComboBox<RbxMaterial> reel1Combo = new JComboBox<>(new DefaultComboBoxModel<>(materialChoices));
		reel1Combo.setRenderer(materialRenderer);
		reel1Combo.setSelectedIndex(0);

		// First entry is a null "(none)" choice — no head attached.
		java.util.Vector<RbxPrintHead> headChoices = new java.util.Vector<>();
		headChoices.add(null);
		headChoices.addAll(printHeadLibrary.getPrintHeads());
		JComboBox<RbxPrintHead> headCombo = new JComboBox<>(new DefaultComboBoxModel<>(headChoices));
		headCombo.setRenderer(PrinterManagerTestApp.<RbxPrintHead>comboRenderer(h -> h == null ? "(none)" : h.getName()));
		RbxPrinter initialModel = (RbxPrinter) modelCombo.getSelectedItem();
		RbxPrintHead defaultHead = initialModel == null || initialModel.getCompatibleHeads().isEmpty()
				? null
				: printHeadLibrary.findById(initialModel.getCompatibleHeads().get(0)).orElse(null);
		headCombo.setSelectedItem(defaultHead);

		JTextField serialField = new JTextField("VP" + System.currentTimeMillis() % 100000);
		JTextField nameField = new JTextField("Virtual Printer");

		JPanel grid = new JPanel(new GridBagLayout());
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.insets = new Insets(4, 4, 4, 4);
		gbc.fill = GridBagConstraints.HORIZONTAL;
		addFormRow(grid, gbc, 0, "Model:", modelCombo);
		addFormRow(grid, gbc, 1, "Serial:", serialField);
		addFormRow(grid, gbc, 2, "Name:", nameField);
		addFormRow(grid, gbc, 3, "Head:", headCombo);
		addFormRow(grid, gbc, 4, "Reel 0:", reel0Combo);
		addFormRow(grid, gbc, 5, "Reel 1:", reel1Combo);

		int result = JOptionPane.showConfirmDialog(owner, grid, "Add Virtual Printer",
				JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		if (result != JOptionPane.OK_OPTION)
			return;

		RbxPrinter model = (RbxPrinter) modelCombo.getSelectedItem();
		if (model == null)
			return;

		VirtualPrinterConfig config = new VirtualPrinterConfig(
				model.getId(), serialField.getText(), nameField.getText(), "FF8800",
				(RbxPrintHead) headCombo.getSelectedItem(),
				(RbxMaterial) reel0Combo.getSelectedItem(),
				(RbxMaterial) reel1Combo.getSelectedItem());
		printerManager.connectVirtual(config);
	}

	private static void addFormRow(JPanel grid, GridBagConstraints gbc, int row, String label, Component field)
	{
		gbc.gridx = 0;
		gbc.gridy = row;
		gbc.weightx = 0;
		grid.add(new JLabel(label), gbc);
		gbc.gridx = 1;
		gbc.weightx = 1;
		grid.add(field, gbc);
	}

	/** Non-modal window live-updated from the printer's polled state; unbinds its listener on close. */
	private void showStatusDialog(RegisteredPrinter printer, java.awt.Window owner)
	{
		JTextArea stateArea = new JTextArea(printer.getState().toString());
		stateArea.setEditable(false);
		stateArea.setLineWrap(true);
		stateArea.setWrapStyleWord(true);
		stateArea.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 11));

		java.util.function.Consumer<PrinterState> listener =
				newState -> SwingUtilities.invokeLater(() -> stateArea.setText(newState.toString()));
		printer.addStateListener(listener);

		JDialog dialog = new JDialog(owner, "Printer state — " + printer.getIdentity());
		dialog.setContentPane(new JScrollPane(stateArea));
		dialog.setPreferredSize(new Dimension(480, 360));
		dialog.addWindowListener(new java.awt.event.WindowAdapter()
		{
			@Override
			public void windowClosed(java.awt.event.WindowEvent e)
			{
				printer.removeStateListener(listener);
			}
		});
		dialog.pack();
		dialog.setLocationRelativeTo(owner);
		dialog.setVisible(true);
	}

	// --- Command panel ---

	private JPanel buildCommandPanel(JList<RegisteredPrinter> list)
	{
		JLabel heading = sectionHeading("Send Command");

		JComboBox<TxPacketTypeEnum> commandCombo = new JComboBox<>(
				new java.util.Vector<>(INFORMATIONAL_PACKET_TYPES));
		commandCombo.setSelectedIndex(0);

		JButton sendBtn = new JButton("Send");
		sendBtn.setEnabled(false);

		JTextArea transcriptArea = new JTextArea();
		transcriptArea.setEditable(false);
		transcriptArea.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 11));

		JButton clearTranscriptBtn = new JButton("Clear");
		clearTranscriptBtn.addActionListener(e -> transcriptArea.setText(""));

		Runnable updateSendEnabled = () ->
		{
			RegisteredPrinter sel = list.getSelectedValue();
			sendBtn.setEnabled(sel != null
					&& sel.getStatus() == ConnectionStatus.CONNECTED
					&& commandCombo.getSelectedItem() != null);
		};

		list.addListSelectionListener(e -> updateSendEnabled.run());
		commandCombo.addActionListener(e -> updateSendEnabled.run());
		// Status changes on any tracked printer (including the selected one) re-fire this.
		printerManager.addChangeListener(() -> SwingUtilities.invokeLater(updateSendEnabled));

		sendBtn.addActionListener(e ->
		{
			RegisteredPrinter printer = list.getSelectedValue();
			TxPacketTypeEnum type = (TxPacketTypeEnum) commandCombo.getSelectedItem();
			if (printer == null || type == null)
				return;

			sendBtn.setEnabled(false);

			RoboxTxPacket tx = RoboxTxPacketFactory.createPacket(type);
			String requestLine = String.format(
					"[%s] --> SEND  %s  cmd=0x%02X  to %s%n    tx bytes: %s%n",
					LocalTime.now().format(TIMESTAMP_FORMAT),
					type.name(),
					type.getCommandByte(),
					printer.getIdentity(),
					bytesToHex(tx.toByteArray()));
			appendLog(transcriptArea, requestLine);
			appendLog(logArea, "> SEND " + type.name() + " to " + printer.getIdentity() + "\n");

			long startNanos = System.nanoTime();
			// The channel already serializes I/O on its own dedicated thread — no separate
			// send-worker executor needed here.
			printer.getChannel().send(tx).whenComplete((rx, ex) ->
			{
				String responseLine;
				if (ex == null)
				{
					long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
					responseLine = String.format(
							"[%s] <-- RECV  %s  (%d ms)%n    %s%n",
							LocalTime.now().format(TIMESTAMP_FORMAT),
							rx.getPacketType(),
							elapsedMs,
							rx.toString().replace("\n", "\n    "));
				}
				else
				{
					responseLine = String.format(
							"[%s] <-- ERROR: %s%n",
							LocalTime.now().format(TIMESTAMP_FORMAT),
							errorMessage(ex));
				}

				final String finalResponseLine = responseLine;
				SwingUtilities.invokeLater(() ->
				{
					appendLog(transcriptArea, finalResponseLine);
					appendLog(logArea, finalResponseLine);
					updateSendEnabled.run();
				});
			});
		});

		JPanel sendRow = new JPanel(new FlowLayout(FlowLayout.LEFT));
		sendRow.add(new JLabel("Command:"));
		sendRow.add(commandCombo);
		sendRow.add(sendBtn);

		JPanel transcriptHeader = new JPanel(new FlowLayout(FlowLayout.LEFT));
		transcriptHeader.add(sectionHeading("Transcript"));
		transcriptHeader.add(clearTranscriptBtn);

		JPanel panel = new JPanel();
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 12, 4, 12));
		panel.add(heading);
		panel.add(sendRow);
		panel.add(transcriptHeader);
		panel.add(new JScrollPane(transcriptArea));
		return panel;
	}

	/**
	 * Recovers the original failure message from a {@link org.rbxslicer.printer.manager.PrinterConnectionException}
	 * wrapped in the {@link CompletionException} that {@code PrinterCommsChannel} completes futures with.
	 */
	private static String errorMessage(Throwable ex)
	{
		Throwable cause = (ex instanceof CompletionException && ex.getCause() != null) ? ex.getCause() : ex;
		return cause.getMessage();
	}

	/** Formats bytes as space-separated uppercase hex, e.g. {@code "B0 00 01"}. */
	private static String bytesToHex(byte[] bytes)
	{
		StringBuilder sb = new StringBuilder(bytes.length * 3);
		for (byte b : bytes)
		{
			if (sb.length() > 0)
				sb.append(' ');
			sb.append(String.format("%02X", b));
		}
		return sb.toString();
	}

	// --- Log panel ---

	private static JTextArea buildLogArea()
	{
		JTextArea area = new JTextArea();
		area.setEditable(false);
		area.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 11));
		area.setLineWrap(false);
		return area;
	}

	private static JPanel buildLogPanel(JTextArea logArea)
	{
		JLabel heading = sectionHeading("Log");
		JButton clearBtn = new JButton("Clear");
		clearBtn.addActionListener(e -> logArea.setText(""));

		JPanel header = new JPanel(new FlowLayout(FlowLayout.LEFT));
		header.add(heading);
		header.add(clearBtn);

		JPanel panel = new JPanel(new BorderLayout(4, 4));
		panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 12, 12, 12));
		panel.add(header, BorderLayout.NORTH);
		panel.add(new JScrollPane(logArea), BorderLayout.CENTER);
		return panel;
	}

	private static JLabel sectionHeading(String text)
	{
		JLabel lbl = new JLabel(text);
		lbl.setFont(lbl.getFont().deriveFont(java.awt.Font.BOLD, 13f));
		return lbl;
	}

	private static JPanel verticalPanel(Component... children)
	{
		JPanel panel = new JPanel();
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		for (Component c : children)
			panel.add(c);
		return panel;
	}

	/** Appends a line; trims from top beyond ~100k chars to avoid unbounded growth. */
	private static void appendLog(JTextArea area, String line)
	{
		area.append(line);
		int length = area.getDocument().getLength();
		if (length > 100_000)
		{
			try
			{
				area.getDocument().remove(0, length - 90_000);
			}
			catch (javax.swing.text.BadLocationException ignored) {}
		}
		area.setCaretPosition(area.getDocument().getLength());
	}

	// -------------------------------------------------------------------------
	// Filter / model refresh helpers
	// -------------------------------------------------------------------------

	private List<DiscoveredServer> lastDiscoveredRoots = List.of();
	private List<DiscoveredPrinter> lastDiscoveredNetworkPrinters = List.of();

	private void refreshRegisteredRoots()
	{
		Object sel = registeredRootsList.getSelectedValue();
		registeredRootsModel.clear();
		for (RegisteredServer r : rootManager.getRegisteredRoots())
			registeredRootsModel.addElement(r);
		registeredRootsList.setSelectedValue(sel, false);
	}

	private void refreshRegisteredPrinters()
	{
		Object sel = registeredPrintersList.getSelectedValue();
		registeredPrintersModel.clear();
		for (RegisteredPrinter p : printerManager.getRegisteredPrinters())
			registeredPrintersModel.addElement(p);
		registeredPrintersList.setSelectedValue(sel, false);
	}

	/**
	 * Refreshes discovered Roots excluding any already registered (regardless of status).
	 */
	private void refreshDiscoveredRoots(List<DiscoveredServer> latest)
	{
		if (latest == null)
			return;
		lastDiscoveredRoots = latest;
		SwingUtilities.invokeLater(this::refreshDiscoveredRootsFromModel);
	}

	private void refreshDiscoveredRootsFromModel()
	{
		Set<String> registeredAddresses = new HashSet<>();
		for (RegisteredServer r : rootManager.getRegisteredRoots())
			registeredAddresses.add(r.getDiscoveredRoot().getServerAddress());

		discoveredRootsModel.clear();
		for (DiscoveredServer r : lastDiscoveredRoots)
			if (!registeredAddresses.contains(r.getServerAddress()))
				discoveredRootsModel.addElement(r);
	}

	/**
	 * Refreshes discovered network printers excluding any already registered (regardless of status)
	 * and any whose server address no longer belongs to a registered Root.
	 *
	 * <p>The root-address guard eliminates the flash that would otherwise occur when a Root is
	 * forgotten: the Root is removed from {@code registeredRoots} before {@code onRootForgotten}
	 * fires, so its printers are already invisible here even if the stale discovery cache still
	 * lists them.
	 */
	private void refreshDiscoveredNetworkPrinters(List<DiscoveredPrinter> latest)
	{
		if (latest == null)
			return;
		lastDiscoveredNetworkPrinters = latest;
		SwingUtilities.invokeLater(this::refreshDiscoveredPrintersFromModel);
	}

	private void refreshDiscoveredPrintersFromModel()
	{
		Set<String> registeredSerials = new HashSet<>();
		for (RegisteredPrinter p : printerManager.getRegisteredPrinters())
		{
			String serial = p.getDiscoveredPrinter().getSerialNumber();
			if (serial != null && !serial.isBlank())
				registeredSerials.add(serial);
		}

		discoveredNetworkPrintersModel.clear();
		for (DiscoveredPrinter dp : lastDiscoveredNetworkPrinters)
		{
			boolean rootRegistered = rootManager.getRegisteredRoots().stream()
					.anyMatch(r -> r.getDiscoveredRoot().getServerAddress().equals(dp.getServerAddress()));
			if (!rootRegistered)
				continue;
			String serial = dp.getSerialNumber();
			if (serial == null || serial.isBlank() || !registeredSerials.contains(serial))
				discoveredNetworkPrintersModel.addElement(dp);
		}
	}

	// -------------------------------------------------------------------------
	// Renderers
	// -------------------------------------------------------------------------

	private static <T> DefaultListCellRenderer labelRenderer(Function<T, String> format)
	{
		return new DefaultListCellRenderer()
		{
			@Override
			@SuppressWarnings("unchecked")
			public Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean isSelected, boolean cellHasFocus)
			{
				String text = value == null ? null : format.apply((T) value);
				return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
			}
		};
	}

	private static <T> DefaultListCellRenderer comboRenderer(Function<T, String> format)
	{
		return new DefaultListCellRenderer()
		{
			@Override
			@SuppressWarnings("unchecked")
			public Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean isSelected, boolean cellHasFocus)
			{
				String text = format.apply((T) value);
				return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
			}
		};
	}

	private final class RegisteredPrinterRenderer extends DefaultListCellRenderer
	{
		@Override
		public Component getListCellRendererComponent(JList<?> list, Object value, int index,
				boolean isSelected, boolean cellHasFocus)
		{
			String text = null;
			if (value instanceof RegisteredPrinter item)
			{
				DiscoveredPrinter dp = item.getDiscoveredPrinter();
				String definitionName = item.getDefinition()
						.map(RbxPrinter::getName)
						.orElse("unknown model: " + dp.getModel());
				String serial = dp.getSerialNumber();
				String label = (serial != null && !serial.isBlank()) ? serial : item.getIdentity();
				text = label
						+ "  [" + item.getType() + "]"
						+ "  " + dp.getFriendlyName()
						+ "  (" + definitionName + ")"
						+ "  —  " + item.getStatus();
			}
			return super.getListCellRendererComponent(list, text, index, isSelected, cellHasFocus);
		}
	}
}
