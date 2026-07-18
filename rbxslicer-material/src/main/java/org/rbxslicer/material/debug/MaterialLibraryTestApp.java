package org.rbxslicer.material.debug;

import java.io.IOException;
import java.nio.file.Files;

import org.rbxslicer.material.MaterialEntry;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialOrigin;
import org.rbxslicer.material.RbxMaterial;

import javafx.application.Application;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;

/**
 * Debug harness for browsing the loaded material library, and exercising the override/reset
 * feature: "Save as override" writes an edited copy of the selected material back with the same
 * id (shadowing a default), "Reset / delete" removes the user file behind the selection. Run via
 * {@code mvn javafx:run}.
 */
public class MaterialLibraryTestApp extends Application
{
	private MaterialLibraryManager manager;
	private TableView<MaterialEntry> table;
	private Label status;

	@Override
	public void start(Stage stage) throws IOException
	{
		manager = new MaterialLibraryManager(Files.createTempDirectory("rbxmaterial-debug"));

		table = new TableView<>();
		refresh();

		TableColumn<MaterialEntry, String> nameColumn = new TableColumn<>("Name");
		nameColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getMaterial().getName()));

		TableColumn<MaterialEntry, String> materialColumn = new TableColumn<>("Material");
		materialColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getMaterial().getMaterial().getFriendlyName()));

		TableColumn<MaterialEntry, String> idColumn = new TableColumn<>("ID");
		idColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getMaterial().getId()));

		TableColumn<MaterialEntry, String> originColumn = new TableColumn<>("Origin");
		originColumn.setCellValueFactory(data
				-> new SimpleStringProperty(data.getValue().getOrigin().name()));

		TableColumn<MaterialEntry, Rectangle> colourColumn = new TableColumn<>("Colour");
		colourColumn.setCellValueFactory(data ->
		{
			Rectangle swatch = new Rectangle(16, 16);
			try
			{
				swatch.setFill(Color.web("#" + data.getValue().getMaterial().getDisplayColourHex()));
			}
			catch (IllegalArgumentException e)
			{
				swatch.setFill(Color.TRANSPARENT);
			}
			return new javafx.beans.property.SimpleObjectProperty<>(swatch);
		});

		TableColumn<MaterialEntry, Number> nozzleColumn = new TableColumn<>("Nozzle °C");
		nozzleColumn.setCellValueFactory(data
				-> new javafx.beans.property.SimpleIntegerProperty(data.getValue().getMaterial().getNozzleTemperatureC()));

		TableColumn<MaterialEntry, Number> bedColumn = new TableColumn<>("Bed °C");
		bedColumn.setCellValueFactory(data
				-> new javafx.beans.property.SimpleIntegerProperty(data.getValue().getMaterial().getBedTemperatureC()));

		table.getColumns().addAll(nameColumn, materialColumn, idColumn, originColumn, colourColumn, nozzleColumn, bedColumn);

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

		stage.setTitle("Material Library — Debug");
		stage.setScene(new Scene(root, 900, 600));
		stage.show();
	}

	private void saveOverrideOfSelected()
	{
		MaterialEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null)
			return;

		RbxMaterial m = selected.getMaterial();
		RbxMaterial edited = new RbxMaterial(m.getId(), m.getName() + " (edited)", m.getMaterial(),
				m.getBrand(), m.getCategory(), m.getDiameterMm(), m.getFilamentMultiplier(),
				m.getFeedRateMultiplier(), m.getAmbientTemperatureC(), m.getFirstLayerBedTemperatureC(),
				m.getBedTemperatureC(), m.getFirstLayerNozzleTemperatureC(), m.getNozzleTemperatureC() + 5,
				m.getDisplayColourHex(), m.getCostGbpPerKg(), m.getDefaultLengthM(), m.isFilled());

		try
		{
			manager.saveUserMaterial(edited);
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to save override: " + ex.getMessage()).showAndWait();
		}
	}

	private void resetSelected()
	{
		MaterialEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.deleteUserMaterial(selected.getMaterial().getId());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to delete: " + ex.getMessage()).showAndWait();
		}
	}

	private void copySelected()
	{
		MaterialEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null)
			return;

		try
		{
			manager.copyMaterial(selected.getMaterial());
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
			long overridden = manager.getEntries().stream().filter(e -> e.getOrigin() == MaterialOrigin.OVERRIDDEN).count();
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == MaterialOrigin.USER).count();
			status.setText(manager.getEntries().size() + " materials loaded ("
					+ overridden + " overridden, " + user + " user-only)");
		}
	}

	public static void main(String[] args)
	{
		launch(args);
	}
}
