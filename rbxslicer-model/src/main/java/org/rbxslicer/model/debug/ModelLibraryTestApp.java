package org.rbxslicer.model.debug;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelOrigin;
import org.rbxslicer.model.RbxModel;

import javafx.application.Application;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

/**
 * Debug harness for browsing the loaded model library, and exercising add/remove/edit: "Add
 * file…" imports a model via a {@link FileChooser}, "Remove" deletes the selected user model,
 * "Edit description…" edits a user model's description in place. Run via {@code mvn javafx:run}.
 */
public class ModelLibraryTestApp extends Application
{
	private ModelLibraryManager manager;
	private TableView<ModelEntry> table;
	private Label status;
	private Stage stage;

	@Override
	public void start(Stage stage) throws IOException
	{
		this.stage = stage;
		manager = new ModelLibraryManager(Files.createTempDirectory("rbxmodel-debug"));

		table = new TableView<>();
		refresh();

		TableColumn<ModelEntry, String> nameColumn = new TableColumn<>("Name");
		nameColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getModel().getDisplayName()));

		TableColumn<ModelEntry, String> idColumn = new TableColumn<>("ID");
		idColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getModel().getId()));

		TableColumn<ModelEntry, String> originColumn = new TableColumn<>("Origin");
		originColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getOrigin().name()));

		TableColumn<ModelEntry, String> formatColumn = new TableColumn<>("Format");
		formatColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getModel().getFormat()));

		TableColumn<ModelEntry, Number> sizeColumn = new TableColumn<>("Size (bytes)");
		sizeColumn.setCellValueFactory(data -> new SimpleLongProperty(data.getValue().getModel().getFileSizeBytes()));

		TableColumn<ModelEntry, String> addedColumn = new TableColumn<>("Date Added");
		addedColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getModel().getDateAdded()));

		TableColumn<ModelEntry, String> categoriesColumn = new TableColumn<>("Categories");
		categoriesColumn.setCellValueFactory(data -> new SimpleStringProperty(String.join(", ", data.getValue().getModel().getCategories())));

		table.getColumns().addAll(nameColumn, idColumn, originColumn, formatColumn, sizeColumn, addedColumn, categoriesColumn);

		Button addButton = new Button("Add file…");
		addButton.setOnAction(e -> addSelected());

		Button removeButton = new Button("Remove");
		removeButton.setOnAction(e -> removeSelected());

		Button editButton = new Button("Edit description…");
		editButton.setOnAction(e -> editSelected());

		HBox buttons = new HBox(8, addButton, removeButton, editButton);
		buttons.setPadding(new Insets(8));

		status = new Label();
		BorderPane root = new BorderPane(table);
		root.setTop(buttons);
		root.setBottom(status);
		BorderPane.setMargin(status, new Insets(8));

		stage.setTitle("Model Library — Debug");
		stage.setScene(new Scene(root, 900, 600));
		stage.show();
	}

	private void addSelected()
	{
		FileChooser chooser = new FileChooser();
		chooser.setTitle("Select a model file");
		java.io.File file = chooser.showOpenDialog(stage);
		if (file == null)
			return;

		try
		{
			manager.addModel(file.toPath(), "", List.of());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to add model: " + ex.getMessage()).showAndWait();
		}
	}

	private void removeSelected()
	{
		ModelEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.removeModel(selected.getModel().getId());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to remove model: " + ex.getMessage()).showAndWait();
		}
	}

	private void editSelected()
	{
		ModelEntry selected = table.getSelectionModel().getSelectedItem();
		if (selected == null || !selected.isMutable())
			return;

		RbxModel m = selected.getModel();
		TextInputDialog dialog = new TextInputDialog(m.getDescription() == null ? "" : m.getDescription());
		dialog.setTitle("Edit description");
		dialog.setHeaderText(m.getDisplayName());
		Optional<String> result = dialog.showAndWait();
		if (result.isEmpty())
			return;

		try
		{
			manager.updateMetadata(m.getId(), m.getDisplayName(), result.get(), m.getCategories());
			refresh();
		}
		catch (IOException ex)
		{
			new Alert(Alert.AlertType.ERROR, "Failed to update model: " + ex.getMessage()).showAndWait();
		}
	}

	private void refresh()
	{
		table.getItems().setAll(manager.getEntries());
		if (status != null)
		{
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == ModelOrigin.USER).count();
			status.setText(manager.getEntries().size() + " models loaded (" + user + " user-added)");
		}
	}

	public static void main(String[] args)
	{
		launch(args);
	}
}
