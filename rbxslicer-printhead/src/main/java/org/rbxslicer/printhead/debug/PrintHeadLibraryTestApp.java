package org.rbxslicer.printhead.debug;

import java.io.IOException;
import java.nio.file.Files;

import org.rbxslicer.printhead.PrintHeadEntry;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.PrintHeadOrigin;
import org.rbxslicer.printhead.RbxPrintHead;

import javafx.application.Application;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

/**
 * Debug harness for browsing the loaded print head library, and exercising the override/reset
 * feature: "Save as override" writes an edited copy of the selected head back with the same id
 * (shadowing a default), "Reset / delete" removes the user file behind the selection. Run via
 * {@code mvn javafx:run}.
 */
public class PrintHeadLibraryTestApp extends Application
{
	private PrintHeadLibraryManager manager;
	private TableView<PrintHeadEntry> table;
	private Label status;

	@Override
	public void start(Stage stage) throws IOException
	{
		manager = new PrintHeadLibraryManager(Files.createTempDirectory("rbxprinthead-debug"));

		table = new TableView<>();
		refresh();

		TableColumn<PrintHeadEntry, String> nameColumn = new TableColumn<>("Name");
		nameColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getHead().getName()));

		TableColumn<PrintHeadEntry, String> idColumn = new TableColumn<>("ID");
		idColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getHead().getId()));

		TableColumn<PrintHeadEntry, String> typeColumn = new TableColumn<>("Type");
		typeColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getHead().getType().name()));

		TableColumn<PrintHeadEntry, String> valvesColumn = new TableColumn<>("Valves");
		valvesColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getHead().getValves().name()));

		TableColumn<PrintHeadEntry, String> originColumn = new TableColumn<>("Origin");
		originColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getOrigin().name()));

		TableColumn<PrintHeadEntry, Number> nozzlesColumn = new TableColumn<>("Nozzles");
		nozzlesColumn.setCellValueFactory(data
				-> new SimpleIntegerProperty(data.getValue().getHead().getNozzles().size()));

		TableColumn<PrintHeadEntry, Number> zReductionColumn = new TableColumn<>("Z Reduction (mm)");
		zReductionColumn.setCellValueFactory(data
				-> new javafx.beans.property.SimpleFloatProperty(data.getValue().getHead().getZReductionMm()));

		table.getColumns().addAll(nameColumn, idColumn, typeColumn, valvesColumn, originColumn, nozzlesColumn, zReductionColumn);

		Button saveOverrideButton = new Button("Save as override");
		saveOverrideButton.setOnAction(e -> saveOverrideOfSelected());

		Button resetButton = new Button("Reset / delete");
		resetButton.setOnAction(e -> resetSelected());

		Button copyButton = new Button("Copy");
		copyButton.setOnAction(e -> copySelected());

		HBox buttons = new HBox(8, saveOverrideButton, resetButton, copyButton);
		buttons.setPadding(new Insets(8));

		status = new Label();
		BorderPane root = new BorderPane(table);
		root.setTop(buttons);
		root.setBottom(status);
		BorderPane.setMargin(status, new Insets(8));

		stage.setTitle("Print Head Library — Debug");
		stage.setScene(new Scene(root, 900, 600));
		stage.show();
	}

	private void saveOverrideOfSelected()
	{
		PrintHeadEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null)
			return;

		RbxPrintHead h = selected.getHead();
		RbxPrintHead edited = new RbxPrintHead(h.getId(), h.getName() + " (edited)", h.getType(),
				h.getValves(), h.getZReductionMm() + 0.1f, h.getNozzleHeaters(), h.getNozzles());

		try
		{
			manager.saveUserPrintHead(edited);
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to save override: " + ex.getMessage()).showAndWait();
		}
	}

	private void resetSelected()
	{
		PrintHeadEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.deleteUserPrintHead(selected.getHead().getId());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to delete: " + ex.getMessage()).showAndWait();
		}
	}

	private void copySelected()
	{
		PrintHeadEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null)
			return;

		try
		{
			manager.copyPrintHead(selected.getHead());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to copy: " + ex.getMessage()).showAndWait();
		}
	}

	private void refresh()
	{
		table.getItems().setAll(manager.getEntries());
		if (status != null)
		{
			long overridden = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintHeadOrigin.OVERRIDDEN).count();
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintHeadOrigin.USER).count();
			status.setText(manager.getEntries().size() + " print heads loaded ("
					+ overridden + " overridden, " + user + " user-only)");
		}
	}

	public static void main(String[] args)
	{
		launch(args);
	}
}
