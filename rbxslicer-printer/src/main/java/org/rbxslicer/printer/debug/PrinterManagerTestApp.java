package org.rbxslicer.printer.debug;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionException;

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

import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Debug / manual test harness for {@link PrinterManager} and {@link ServerManager}.
 *
 * <p>Not for production use. Launches with {@code mvn javafx:run} from the
 * {@code rbxslicer-printer} directory.
 *
 * <h3>Layout (top to bottom)</h3>
 * <ol>
 *   <li><b>Root servers</b> — discovered Roots (broadcast, unauthenticated) | registered Roots.</li>
 *   <li><b>Printers</b> — discovered network printers (polled from connected Roots) + USB auto-connected | all registered printers.</li>
 *   <li><b>Log</b> — live Log4j2 output from background threads.</li>
 * </ol>
 */
public class PrinterManagerTestApp extends Application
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
	private TextArea logArea;

	/** Discovered Roots not already connected. */
	private final ObservableList<DiscoveredServer> discoveredRoots = FXCollections.observableArrayList();

	/** Discovered network printers not already in the connected list. */
	private final ObservableList<DiscoveredPrinter> discoveredNetworkPrinters =
			FXCollections.observableArrayList();

	// -------------------------------------------------------------------------
	// Application lifecycle
	// -------------------------------------------------------------------------

	@Override
	public void start(Stage stage)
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
		rootDiscoveryService.setOnSucceeded(e -> refreshDiscoveredRoots(rootDiscoveryService.getValue()));
		rootManager.getRegisteredRoots().addListener((ListChangeListener<RegisteredServer>) c ->
		{
			refreshDiscoveredRoots(rootDiscoveryService.getValue());
			refreshDiscoveredNetworkPrinters(networkPrinterDiscoveryService.getValue());
		});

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
		networkPrinterDiscoveryService.setOnSucceeded(
				e -> refreshDiscoveredNetworkPrinters(networkPrinterDiscoveryService.getValue()));

		// When connected printers change, re-filter the discovered list
		printerManager.getRegisteredPrinters().addListener(
				(ListChangeListener<RegisteredPrinter>) c ->
						refreshDiscoveredNetworkPrinters(networkPrinterDiscoveryService.getValue()));

		Scene scene = new Scene(buildRoot(logArea), 1100, 800);
		stage.setTitle("PrinterManager — debug");
		stage.setScene(scene);
		stage.show();

		// start() requires FX thread
		rootManager.start();
		rootDiscoveryService.start();
		printerManager.start();
		networkPrinterDiscoveryService.start();
	}

	@Override
	public void stop()
	{
		rootDiscoveryService.cancel();
		rootManager.stop();
		networkPrinterDiscoveryService.cancel();
		printerManager.stop();
		logAppender.uninstall();
	}

	public static void main(String[] args)
	{
		launch(args);
	}

	// -------------------------------------------------------------------------
	// UI construction
	// -------------------------------------------------------------------------

	private BorderPane buildRoot(TextArea logArea)
	{
		ListView<RegisteredPrinter> registeredPrintersList =
				new ListView<>(printerManager.getRegisteredPrinters());
		registeredPrintersList.setCellFactory(lv -> new RegisteredPrinterCell());
		VBox.setVgrow(registeredPrintersList, Priority.ALWAYS);

		SplitPane split = new SplitPane(
				buildRootsRow(),
				buildPrintersRow(registeredPrintersList),
				buildCommandPanel(registeredPrintersList),
				buildLogPanel(logArea));
		split.setOrientation(Orientation.VERTICAL);
		split.setDividerPositions(0.25, 0.5, 0.75);

		return new BorderPane(split);
	}

	// --- Roots row ---

	private HBox buildRootsRow()
	{
		HBox row = new HBox(12, buildDiscoveredRootsPanel(), buildRegisteredRootsPanel());
		HBox.setHgrow(row.getChildren().get(0), Priority.ALWAYS);
		HBox.setHgrow(row.getChildren().get(1), Priority.ALWAYS);
		row.setPadding(new Insets(8, 12, 4, 12));
		return row;
	}

	private VBox buildDiscoveredRootsPanel()
	{
		Label heading = sectionHeading("Discovered Root Servers");

		ListView<DiscoveredServer> list = new ListView<>(discoveredRoots);
		list.setCellFactory(lv -> new DiscoveredRootCell());
		VBox.setVgrow(list, Priority.ALWAYS);

		TextField pinField = new TextField("0000");
		pinField.setPrefColumnCount(6);
		pinField.setPromptText("PIN");

		Button connectBtn = new Button("Connect");
		connectBtn.setDisable(true);

		list.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) ->
				connectBtn.setDisable(sel == null));

		connectBtn.setOnAction(e ->
		{
			DiscoveredServer sel = list.getSelectionModel().getSelectedItem();
			if (sel != null)
				rootManager.connectRoot(sel, pinField.getText());
		});

		HBox controls = new HBox(8, new Label("PIN:"), pinField, connectBtn);
		return new VBox(4, heading, list, controls);
	}

	private VBox buildRegisteredRootsPanel()
	{
		Label heading = sectionHeading("Registered Root Servers");

		ListView<RegisteredServer> list = new ListView<>(rootManager.getRegisteredRoots());
		list.setCellFactory(lv -> new ConnectedRootCell());
		VBox.setVgrow(list, Priority.ALWAYS);

		Button disconnectBtn = new Button("Disconnect");
		Button forgetBtn = new Button("Forget");
		disconnectBtn.setDisable(true);
		forgetBtn.setDisable(true);

		list.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) ->
		{
			boolean hasSel = sel != null;
			disconnectBtn.setDisable(!hasSel);
			forgetBtn.setDisable(!hasSel);
		});

		disconnectBtn.setOnAction(e ->
		{
			RegisteredServer sel = list.getSelectionModel().getSelectedItem();
			if (sel != null)
				rootManager.disconnect(sel);
		});

		forgetBtn.setOnAction(e ->
		{
			RegisteredServer sel = list.getSelectionModel().getSelectedItem();
			if (sel != null)
				rootManager.forgetRoot(sel);
		});

		HBox buttons = new HBox(8, disconnectBtn, forgetBtn);
		return new VBox(4, heading, list, buttons);
	}

	// --- Printers row ---

	private HBox buildPrintersRow(ListView<RegisteredPrinter> registeredPrintersList)
	{
		HBox row = new HBox(12, buildDiscoveredPrintersPanel(), buildRegisteredPrintersPanel(registeredPrintersList));
		HBox.setHgrow(row.getChildren().get(0), Priority.ALWAYS);
		HBox.setHgrow(row.getChildren().get(1), Priority.ALWAYS);
		row.setPadding(new Insets(4, 12, 4, 12));
		return row;
	}

	private VBox buildDiscoveredPrintersPanel()
	{
		Label heading = sectionHeading("Discovered Network Printers");

		ListView<DiscoveredPrinter> list = new ListView<>(discoveredNetworkPrinters);
		list.setCellFactory(lv -> new DiscoveredPrinterCell());
		VBox.setVgrow(list, Priority.ALWAYS);

		Button connectBtn = new Button("Connect");
		connectBtn.setDisable(true);

		list.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) ->
				connectBtn.setDisable(sel == null));

		connectBtn.setOnAction(e ->
		{
			DiscoveredPrinter sel = list.getSelectionModel().getSelectedItem();
			if (sel != null)
			{
				RegisteredServer via = rootManager.connectedRootForAddress(sel.getServerAddress());
				printerManager.connectNetwork(sel, via);
			}
		});

		return new VBox(4, heading, list, connectBtn);
	}

	private VBox buildRegisteredPrintersPanel(ListView<RegisteredPrinter> list)
	{
		Label heading = sectionHeading("Registered Printers");
		VBox.setVgrow(list, Priority.ALWAYS);

		Button addVirtualBtn = new Button("Add Virtual Printer…");
		Button disconnectBtn = new Button("Disconnect");
		Button forgetBtn = new Button("Forget (network/virtual)");
		disconnectBtn.setDisable(true);
		forgetBtn.setDisable(true);

		list.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) ->
		{
			boolean hasSel = sel != null;
			disconnectBtn.setDisable(!hasSel || sel.getType() == ConnectionType.VIRTUAL);
			forgetBtn.setDisable(!hasSel
					|| (sel.getType() != ConnectionType.NETWORK && sel.getType() != ConnectionType.VIRTUAL));
		});

		addVirtualBtn.setOnAction(e -> showAddVirtualPrinterDialog());

		disconnectBtn.setOnAction(e ->
		{
			RegisteredPrinter sel = list.getSelectionModel().getSelectedItem();
			if (sel != null)
				printerManager.disconnect(sel);
		});

		forgetBtn.setOnAction(e ->
		{
			RegisteredPrinter sel = list.getSelectionModel().getSelectedItem();
			if (sel == null)
				return;
			if (sel.getType() == ConnectionType.VIRTUAL)
				printerManager.forgetVirtual(sel);
			else
				printerManager.forgetNetwork(sel);
		});

		HBox buttons = new HBox(8, addVirtualBtn, disconnectBtn, forgetBtn);
		return new VBox(4, heading, list, buttons);
	}

	/** Dialog to pick a model + reel materials and add a virtual printer via {@link PrinterManager#connectVirtual}. */
	private void showAddVirtualPrinterDialog()
	{
		ComboBox<RbxPrinter> modelCombo = new ComboBox<>(
				FXCollections.observableArrayList(printerDefinitions.getAll()));
		modelCombo.setConverter(new javafx.util.StringConverter<>()
		{
			@Override public String toString(RbxPrinter p) { return p == null ? "" : p.getName() + " (" + p.getId() + ")"; }
			@Override public RbxPrinter fromString(String s) { return null; }
		});
		modelCombo.getSelectionModel().selectFirst();

		// First entry is a null "(none)" choice — an empty reel.
		ObservableList<RbxMaterial> materialChoices = FXCollections.observableArrayList();
		materialChoices.add(null);
		materialChoices.addAll(materialLibrary.getMaterials());
		javafx.util.StringConverter<RbxMaterial> materialConverter = new javafx.util.StringConverter<>()
		{
			@Override public String toString(RbxMaterial m) { return m == null ? "(none)" : m.getName(); }
			@Override public RbxMaterial fromString(String s) { return null; }
		};

		ComboBox<RbxMaterial> reel0Combo = new ComboBox<>(materialChoices);
		reel0Combo.setConverter(materialConverter);
		reel0Combo.getSelectionModel().selectFirst();

		ComboBox<RbxMaterial> reel1Combo = new ComboBox<>(materialChoices);
		reel1Combo.setConverter(materialConverter);
		reel1Combo.getSelectionModel().selectFirst();

		// First entry is a null "(none)" choice — no head attached.
		ObservableList<RbxPrintHead> headChoices = FXCollections.observableArrayList();
		headChoices.add(null);
		headChoices.addAll(printHeadLibrary.getPrintHeads());
		ComboBox<RbxPrintHead> headCombo = new ComboBox<>(headChoices);
		headCombo.setConverter(new javafx.util.StringConverter<>()
		{
			@Override public String toString(RbxPrintHead h) { return h == null ? "(none)" : h.getName(); }
			@Override public RbxPrintHead fromString(String s) { return null; }
		});
		RbxPrinter initialModel = modelCombo.getSelectionModel().getSelectedItem();
		RbxPrintHead defaultHead = initialModel == null || initialModel.getCompatibleHeads().isEmpty()
				? null
				: printHeadLibrary.findById(initialModel.getCompatibleHeads().get(0)).orElse(null);
		headCombo.getSelectionModel().select(defaultHead);

		TextField serialField = new TextField("VP" + System.currentTimeMillis() % 100000);
		TextField nameField = new TextField("Virtual Printer");

		GridPane grid = new GridPane();
		grid.setHgap(8);
		grid.setVgap(8);
		grid.addRow(0, new Label("Model:"), modelCombo);
		grid.addRow(1, new Label("Serial:"), serialField);
		grid.addRow(2, new Label("Name:"), nameField);
		grid.addRow(3, new Label("Head:"), headCombo);
		grid.addRow(4, new Label("Reel 0:"), reel0Combo);
		grid.addRow(5, new Label("Reel 1:"), reel1Combo);

		Dialog<Void> dialog = new Dialog<>();
		dialog.setTitle("Add Virtual Printer");
		dialog.getDialogPane().setContent(grid);
		dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

		dialog.setResultConverter(button ->
		{
			if (button != ButtonType.OK)
				return null;

			RbxPrinter model = modelCombo.getSelectionModel().getSelectedItem();
			if (model == null)
				return null;

			VirtualPrinterConfig config = new VirtualPrinterConfig(
					model.getId(), serialField.getText(), nameField.getText(), "FF8800",
					headCombo.getSelectionModel().getSelectedItem(),
					reel0Combo.getSelectionModel().getSelectedItem(),
					reel1Combo.getSelectionModel().getSelectedItem());
			printerManager.connectVirtual(config);
			return null;
		});

		dialog.showAndWait();
	}

	// --- Command panel ---

	private VBox buildCommandPanel(ListView<RegisteredPrinter> list)
	{
		Label heading = sectionHeading("Send Command");

		ComboBox<TxPacketTypeEnum> commandCombo = new ComboBox<>(
				FXCollections.observableArrayList(INFORMATIONAL_PACKET_TYPES));
		commandCombo.getSelectionModel().selectFirst();

		Button sendBtn = new Button("Send");
		sendBtn.setDisable(true);

		TextArea transcriptArea = new TextArea();
		transcriptArea.setEditable(false);
		transcriptArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
		transcriptArea.setPromptText("Sent commands and responses will appear here");
		VBox.setVgrow(transcriptArea, Priority.ALWAYS);

		Button clearTranscriptBtn = new Button("Clear");
		clearTranscriptBtn.setOnAction(e -> transcriptArea.clear());

		// Holder for the per-printer status listener so it can be removed on selection change
		@SuppressWarnings("unchecked")
		ChangeListener<ConnectionStatus>[] statusListenerHolder = new ChangeListener[1];

		Runnable updateSendEnabled = () ->
		{
			RegisteredPrinter sel = list.getSelectionModel().getSelectedItem();
			sendBtn.setDisable(
					sel == null
					|| sel.getStatus() != ConnectionStatus.CONNECTED
					|| commandCombo.getSelectionModel().getSelectedItem() == null);
		};

		list.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) ->
		{
			// Remove status listener from the previously selected printer
			if (old != null && statusListenerHolder[0] != null)
			{
				old.statusProperty().removeListener(statusListenerHolder[0]);
				statusListenerHolder[0] = null;
			}

			// Watch the newly selected printer's status so Send re-enables on connect/disconnect
			if (sel != null)
			{
				ChangeListener<ConnectionStatus> listener = (o, oldStatus, newStatus) -> updateSendEnabled.run();
				statusListenerHolder[0] = listener;
				sel.statusProperty().addListener(listener);
			}

			updateSendEnabled.run();
		});

		commandCombo.getSelectionModel().selectedItemProperty().addListener(
				(obs, old, sel) -> updateSendEnabled.run());

		sendBtn.setOnAction(e ->
		{
			RegisteredPrinter printer = list.getSelectionModel().getSelectedItem();
			TxPacketTypeEnum type = commandCombo.getSelectionModel().getSelectedItem();
			if (printer == null || type == null)
				return;

			sendBtn.setDisable(true);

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
				Platform.runLater(() ->
				{
					appendLog(transcriptArea, finalResponseLine);
					appendLog(logArea, finalResponseLine);
					updateSendEnabled.run();
				});
			});
		});

		HBox sendRow = new HBox(8, new Label("Command:"), commandCombo, sendBtn);
		HBox transcriptHeader = new HBox(8, sectionHeading("Transcript"), clearTranscriptBtn);

		VBox panel = new VBox(4, heading, sendRow, transcriptHeader, transcriptArea);
		panel.setPadding(new Insets(4, 12, 4, 12));
		return panel;
	}

	/**
	 * Recovers the original failure message from a {@link PrinterConnectionException} wrapped in
	 * the {@link CompletionException} that {@code PrinterCommsChannel} completes futures with.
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

	private static TextArea buildLogArea()
	{
		TextArea area = new TextArea();
		area.setEditable(false);
		area.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
		area.setWrapText(false);
		return area;
	}

	private static VBox buildLogPanel(TextArea logArea)
	{
		Label heading = sectionHeading("Log");
		Button clearBtn = new Button("Clear");
		clearBtn.setOnAction(e -> logArea.clear());

		HBox header = new HBox(8, heading, clearBtn);
		VBox.setVgrow(logArea, Priority.ALWAYS);

		VBox panel = new VBox(4, header, logArea);
		panel.setPadding(new Insets(4, 12, 12, 12));
		return panel;
	}

	private static Label sectionHeading(String text)
	{
		Label lbl = new Label(text);
		lbl.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
		return lbl;
	}

	/** Appends a line; trims from top beyond ~100k chars to avoid unbounded growth. */
	private static void appendLog(TextArea area, String line)
	{
		String current = area.getText();
		if (current.length() > 100_000)
		{
			int cut = current.indexOf('\n', current.length() - 90_000);
			area.setText(cut < 0 ? line : current.substring(cut + 1) + line);
		}
		else
		{
			area.appendText(line);
		}
		area.setScrollTop(Double.MAX_VALUE);
	}

	// -------------------------------------------------------------------------
	// Filter helpers
	// -------------------------------------------------------------------------

	/**
	 * Refreshes discovered Roots excluding any already registered (regardless of status).
	 */
	private void refreshDiscoveredRoots(List<DiscoveredServer> latest)
	{
		if (latest == null)
			return;

		Set<String> registeredAddresses = new HashSet<>();
		for (RegisteredServer r : rootManager.getRegisteredRoots())
			registeredAddresses.add(r.getDiscoveredRoot().getServerAddress());

		discoveredRoots.setAll(latest.stream()
				.filter(r -> !registeredAddresses.contains(r.getServerAddress()))
				.toList());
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

		Set<String> registeredSerials = new HashSet<>();
		for (RegisteredPrinter p : printerManager.getRegisteredPrinters())
		{
			String serial = p.getDiscoveredPrinter().getSerialNumber();
			if (serial != null && !serial.isBlank())
				registeredSerials.add(serial);
		}

		discoveredNetworkPrinters.setAll(latest.stream()
				.filter(dp ->
				{
					boolean rootRegistered = rootManager.getRegisteredRoots().stream()
							.anyMatch(r -> r.getDiscoveredRoot().getServerAddress().equals(dp.getServerAddress()));
					if (!rootRegistered)
						return false;
					String serial = dp.getSerialNumber();
					return serial == null || serial.isBlank() || !registeredSerials.contains(serial);
				})
				.toList());
	}

	// -------------------------------------------------------------------------
	// List cells
	// -------------------------------------------------------------------------

	private static final class DiscoveredRootCell extends ListCell<DiscoveredServer>
	{
		@Override
		protected void updateItem(DiscoveredServer item, boolean empty)
		{
			super.updateItem(item, empty);
			if (empty || item == null)
			{
				setText(null);
				return;
			}
			setText(item.getName()
					+ "  @" + item.getServerAddress()
					+ "  v" + item.getServerVersion()
					+ "  [" + item.getPrinterCount() + " printer(s)]");
		}
	}

	private static final class ConnectedRootCell extends ListCell<RegisteredServer>
	{
		@Override
		protected void updateItem(RegisteredServer item, boolean empty)
		{
			super.updateItem(item, empty);
			textProperty().unbind();
			if (empty || item == null)
			{
				setText(null);
				return;
			}
			textProperty().bind(Bindings.createStringBinding(
					() -> item.getDiscoveredRoot().getName()
							+ "  @" + item.getDiscoveredRoot().getServerAddress()
							+ "  —  " + item.getStatus(),
					item.statusProperty()));
		}
	}

	private static final class DiscoveredPrinterCell extends ListCell<DiscoveredPrinter>
	{
		@Override
		protected void updateItem(DiscoveredPrinter item, boolean empty)
		{
			super.updateItem(item, empty);
			if (empty || item == null)
			{
				setText(null);
				return;
			}
			setText(item.getFriendlyName()
					+ "  @" + item.getServerAddress()
					+ "  [" + item.getSerialNumber() + "]");
		}
	}

	private static final class RegisteredPrinterCell extends ListCell<RegisteredPrinter>
	{
		private final Label label = new Label();
		private final Button statusBtn = new Button("Status…");
		private final HBox graphic = new HBox(8, label, statusBtn);

		RegisteredPrinterCell()
		{
			HBox.setHgrow(label, Priority.ALWAYS);
			statusBtn.setOnAction(e ->
			{
				RegisteredPrinter item = getItem();
				if (item != null)
					showStatusDialog(item);
			});
		}

		@Override
		protected void updateItem(RegisteredPrinter item, boolean empty)
		{
			super.updateItem(item, empty);
			label.textProperty().unbind();
			if (empty || item == null)
			{
				setGraphic(null);
				return;
			}
			label.textProperty().bind(Bindings.createStringBinding(
					() ->
					{
						DiscoveredPrinter dp = item.getDiscoveredPrinter();
						String definitionName = item.getDefinition()
								.map(RbxPrinter::getName)
								.orElse("unknown model: " + dp.getModel());
						String serial = dp.getSerialNumber();
						String label = (serial != null && !serial.isBlank()) ? serial : item.getIdentity();
						return label
								+ "  [" + item.getType() + "]"
								+ "  " + dp.getFriendlyName()
								+ "  (" + definitionName + ")"
								+ "  —  " + item.getStatus();
					},
					item.statusProperty()));
			setGraphic(graphic);
		}

		/** Modal dialog live-bound to the printer's polled state; unbinds its listener on close. */
		private static void showStatusDialog(RegisteredPrinter printer)
		{
			TextArea stateArea = new TextArea(printer.getState().toString());
			stateArea.setEditable(false);
			stateArea.setWrapText(true);
			stateArea.setStyle("-fx-font-family: monospace; -fx-font-size: 11px;");
			stateArea.setPrefSize(480, 360);

			ChangeListener<PrinterState> listener = (obs, old, sel) -> stateArea.setText(sel.toString());
			printer.stateProperty().addListener(listener);

			Dialog<Void> dialog = new Dialog<>();
			dialog.setTitle("Printer state — " + printer.getIdentity());
			dialog.getDialogPane().setContent(stateArea);
			dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
			dialog.setOnHidden(e -> printer.stateProperty().removeListener(listener));
			dialog.show();
		}
	}
}
