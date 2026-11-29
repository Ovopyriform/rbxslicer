package org.rbxslicer.model.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelOrigin;
import org.rbxslicer.model.RbxModel;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for the multi-library {@link ModelLibraryManager}: a library selector drives a
 * models table for whichever library is selected. "Open library…" / "New library…" / "Close
 * library" / "Make active" exercise the open set; "Add to selected" / "Add to ACTIVE" exercise
 * both add paths so the active-library routing (decision: {@code addModel} always targets the
 * active library, independent of what's selected in this UI) is visible by exercising them side
 * by side. Backed by a real {@link PreferencesModelLibraryRegistryStore} — not a throwaway temp
 * directory — so relaunching this app demonstrably reopens whatever was open last time; "Forget
 * all libraries" clears that real preferences node for a clean slate. Run via {@code mvn exec:exec}.
 */
public class ModelLibraryTestApp
{
	private static final String[] COLUMNS = {"Fav", "Name", "ID", "Format", "Size (bytes)", "Date Added", "Categories"};

	private ModelLibraryManager manager;
	private JComboBox<ModelLibrary> libraryCombo;
	private ModelTableModel tableModel;
	private JTable table;
	private JCheckBox favouritesOnlyCheckbox;
	private JLabel status;
	private JFrame frame;

	private void start(JFrame frame)
	{
		this.frame = frame;
		// Bean-provided manager auto-creates ~/.rbxslicer/My Models.rbxmlib on first run — see
		// ModelInjectFactory. Override with -Drbxslicer.userdir.models=<path>, or "none" to disable.
		manager = BeanScope.builder().build().get(ModelLibraryManager.class);

		libraryCombo = new JComboBox<>();
		libraryCombo.setRenderer(new LibraryCellRenderer());
		libraryCombo.addActionListener(e -> refreshTable());

		JButton openButton = new JButton("Open library…");
		openButton.addActionListener(e -> openLibrary());

		JButton newButton = new JButton("New library…");
		newButton.addActionListener(e -> newLibrary());

		JButton closeButton = new JButton("Close library");
		closeButton.addActionListener(e -> closeSelectedLibrary());

		JButton activeButton = new JButton("Make active");
		activeButton.addActionListener(e -> makeSelectedLibraryActive());

		JButton forgetAllButton = new JButton("Forget all libraries");
		forgetAllButton.addActionListener(e -> forgetAllLibraries());

		JButton editLibraryButton = new JButton("Edit library…");
		editLibraryButton.addActionListener(e -> editSelectedLibrary());

		JPanel libraryPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
		libraryPanel.add(new JLabel("Library:"));
		libraryPanel.add(libraryCombo);
		libraryPanel.add(openButton);
		libraryPanel.add(newButton);
		libraryPanel.add(closeButton);
		libraryPanel.add(activeButton);
		libraryPanel.add(editLibraryButton);
		libraryPanel.add(forgetAllButton);

		tableModel = new ModelTableModel();
		table = new JTable(tableModel);

		JButton addToSelectedButton = new JButton("Add to selected…");
		addToSelectedButton.addActionListener(e -> addModel(selectedLibrary()));

		JButton addToActiveButton = new JButton("Add to ACTIVE…");
		addToActiveButton.addActionListener(e -> addModel(manager.getActiveLibrary().orElse(null)));

		JButton removeButton = new JButton("Remove");
		removeButton.addActionListener(e -> removeSelectedModel());

		JButton editButton = new JButton("Edit description…");
		editButton.addActionListener(e -> editSelectedModel());

		JButton toggleFavouriteButton = new JButton("Toggle favourite");
		toggleFavouriteButton.addActionListener(e -> toggleSelectedFavourite());

		favouritesOnlyCheckbox = new JCheckBox("Show favourites only");
		favouritesOnlyCheckbox.addActionListener(e -> refreshTable());

		JPanel modelButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		modelButtons.add(addToSelectedButton);
		modelButtons.add(addToActiveButton);
		modelButtons.add(removeButton);
		modelButtons.add(editButton);
		modelButtons.add(toggleFavouriteButton);
		modelButtons.add(favouritesOnlyCheckbox);

		JPanel north = new JPanel(new BorderLayout());
		north.add(libraryPanel, BorderLayout.NORTH);
		north.add(modelButtons, BorderLayout.SOUTH);

		status = new JLabel();

		JPanel root = new JPanel(new BorderLayout());
		root.add(north, BorderLayout.NORTH);
		root.add(new JScrollPane(table), BorderLayout.CENTER);
		root.add(status, BorderLayout.SOUTH);

		frame.setTitle("Model Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(1000, 650));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);

		refreshLibraries();
	}

	private ModelLibrary selectedLibrary()
	{
		return (ModelLibrary) libraryCombo.getSelectedItem();
	}

	private RbxModel selectedModel()
	{
		int row = table.getSelectedRow();
		return row < 0 ? null : tableModel.modelAt(table.convertRowIndexToModel(row));
	}

	private void openLibrary()
	{
		JFileChooser chooser = new JFileChooser();
		chooser.setDialogTitle("Open a model library");
		chooser.setFileFilter(new FileNameExtensionFilter("Model library (*.rbxmlib)", "rbxmlib"));
		if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION)
			return;

		try
		{
			manager.openLibrary(chooser.getSelectedFile().toPath());
			refreshLibraries();
		}
		catch (IOException | IllegalArgumentException ex)
		{
			showError("Failed to open library", ex);
		}
	}

	private void newLibrary()
	{
		JFileChooser chooser = new JFileChooser();
		chooser.setDialogTitle("Create a new model library");
		chooser.setSelectedFile(new File(ModelLibraryManager.DEFAULT_LIBRARY_FILENAME));
		if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION)
			return;

		try
		{
			manager.createLibrary(chooser.getSelectedFile().toPath());
			refreshLibraries();
		}
		catch (IOException | IllegalArgumentException ex)
		{
			showError("Failed to create library", ex);
		}
	}

	private void closeSelectedLibrary()
	{
		ModelLibrary library = selectedLibrary();
		if (library == null)
			return;

		manager.closeLibrary(library.getId());
		refreshLibraries();
	}

	private void makeSelectedLibraryActive()
	{
		ModelLibrary library = selectedLibrary();
		if (library == null)
			return;

		if (!manager.setActiveLibrary(library.getId()))
			JOptionPane.showMessageDialog(frame, "Can't make this library active (bundled or read-only).",
					"Not active", JOptionPane.WARNING_MESSAGE);
		refreshLibraries();
	}

	private void editSelectedLibrary()
	{
		ModelLibrary library = selectedLibrary();
		if (library == null)
			return;

		String name = JOptionPane.showInputDialog(frame, "Library name:", library.getDisplayName());
		if (name == null)
			return;
		String description = JOptionPane.showInputDialog(frame, "Library description:",
				library.getDescription() == null ? "" : library.getDescription());
		if (description == null)
			return;

		try
		{
			library.updateLibraryMetadata(name, description);
			refreshLibraries();
		}
		catch (IOException | IllegalStateException ex)
		{
			showError("Failed to update library", ex);
		}
	}

	private void forgetAllLibraries()
	{
		for (ModelLibrary library : List.copyOf(manager.getLibraries()))
			if (library.getOrigin() == ModelOrigin.USER)
				manager.closeLibrary(library.getId());

		try
		{
			Preferences.userRoot().node("/org/rbxslicer/modellibraries").removeNode();
			Preferences.userRoot().node("/org/rbxslicer/modelfavourites").removeNode();
		}
		catch (BackingStoreException ex)
		{
			showError("Failed to clear preferences", ex);
		}
		refreshLibraries();
	}

	private void toggleSelectedFavourite()
	{
		ModelLibrary library = selectedLibrary();
		RbxModel model = selectedModel();
		if (library == null || model == null)
			return;

		boolean nowFavourite = !manager.isFavourite(library.getId(), model.getId());
		manager.setFavourite(library.getId(), model.getId(), nowFavourite);
		refreshTable();
	}

	private void addModel(ModelLibrary target)
	{
		if (target == null)
		{
			JOptionPane.showMessageDialog(frame, "No library to add to.", "No target", JOptionPane.WARNING_MESSAGE);
			return;
		}

		JFileChooser chooser = new JFileChooser();
		chooser.setDialogTitle("Select a model file (.stl, .obj, .step or .stp)");
		if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION)
			return;

		try
		{
			target.addModel(chooser.getSelectedFile().toPath(), "", List.of());
			refreshTable();
		}
		catch (IOException | IllegalStateException | IllegalArgumentException ex)
		{
			showError("Failed to add model", ex);
		}
	}

	private void removeSelectedModel()
	{
		ModelLibrary library = selectedLibrary();
		RbxModel model = selectedModel();
		if (library == null || model == null)
			return;

		try
		{
			library.removeModel(model.getId());
			refreshTable();
		}
		catch (IOException | IllegalStateException ex)
		{
			showError("Failed to remove model", ex);
		}
	}

	private void editSelectedModel()
	{
		ModelLibrary library = selectedLibrary();
		RbxModel model = selectedModel();
		if (library == null || model == null)
			return;

		String result = JOptionPane.showInputDialog(table, model.getDisplayName() + " — description:",
				model.getDescription() == null ? "" : model.getDescription());
		if (result == null)
			return;

		try
		{
			library.updateMetadata(model.getId(), model.getDisplayName(), result, model.getCategories());
			refreshTable();
		}
		catch (IOException | IllegalStateException ex)
		{
			showError("Failed to update model", ex);
		}
	}

	private void refreshLibraries()
	{
		ModelLibrary previouslySelected = selectedLibrary();
		libraryCombo.removeAllItems();
		for (ModelLibrary library : manager.getLibraries())
			libraryCombo.addItem(library);

		if (previouslySelected != null && manager.findLibrary(previouslySelected.getId()).isPresent())
			libraryCombo.setSelectedItem(previouslySelected);
		else if (libraryCombo.getItemCount() > 0)
			libraryCombo.setSelectedIndex(0);

		refreshTable();
	}

	private void refreshTable()
	{
		ModelLibrary library = selectedLibrary();
		String libraryId = library == null ? null : library.getId();
		List<RbxModel> models = library == null ? List.of() : library.getModels();
		if (favouritesOnlyCheckbox.isSelected())
			models = models.stream().filter(m -> manager.isFavourite(libraryId, m.getId())).toList();

		tableModel.setModels(models, manager, libraryId);

		String activeName = manager.getActiveLibrary().map(ModelLibrary::getDisplayName).orElse("(none)");
		status.setText(models.size() + " models"
				+ (library == null ? "" : " in " + library.getDisplayName()) + " — active library: " + activeName);
	}

	private void showError(String title, Exception ex)
	{
		JOptionPane.showMessageDialog(table, title + ": " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
	}

	private static final class LibraryCellRenderer extends DefaultListCellRenderer
	{
		@Override
		public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
				boolean isSelected, boolean cellHasFocus)
		{
			super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
			if (value instanceof ModelLibrary library)
			{
				setText(library.getDisplayName() + " [" + library.getOrigin()
						+ (library.isWritable() ? "" : ", read-only") + "]");
			}
			return this;
		}
	}

	private static final class ModelTableModel extends AbstractTableModel
	{
		private List<RbxModel> models = List.of();
		private ModelLibraryManager manager;
		private String libraryId;

		void setModels(List<RbxModel> models, ModelLibraryManager manager, String libraryId)
		{
			this.models = models;
			this.manager = manager;
			this.libraryId = libraryId;
			fireTableDataChanged();
		}

		RbxModel modelAt(int row)
		{
			return models.get(row);
		}

		@Override public int getRowCount() { return models.size(); }
		@Override public int getColumnCount() { return COLUMNS.length; }
		@Override public String getColumnName(int column) { return COLUMNS[column]; }

		@Override
		public Class<?> getColumnClass(int columnIndex)
		{
			return switch (columnIndex)
			{
				case 0 -> Boolean.class;
				case 4 -> Long.class;
				default -> String.class;
			};
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			RbxModel m = models.get(rowIndex);
			return switch (columnIndex)
			{
				case 0 -> manager.isFavourite(libraryId, m.getId());
				case 1 -> m.getDisplayName();
				case 2 -> m.getId();
				case 3 -> m.getFormat();
				case 4 -> m.getFileSizeBytes();
				case 5 -> m.getDateAdded();
				case 6 -> String.join(", ", m.getCategories());
				default -> null;
			};
		}
	}

	public static void main(String[] args)
	{
		SwingUtilities.invokeLater(() ->
		{
			JFrame frame = new JFrame();
			frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
			new ModelLibraryTestApp().start(frame);
		});
	}
}
