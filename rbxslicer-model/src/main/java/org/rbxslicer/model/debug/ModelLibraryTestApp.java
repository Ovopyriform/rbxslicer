package org.rbxslicer.model.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.model.ModelEntry;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.ModelOrigin;
import org.rbxslicer.model.RbxModel;

/**
 * Debug harness for browsing the loaded model library, and exercising add/remove/edit: "Add
 * file…" imports a model via a {@link JFileChooser}, "Remove" deletes the selected user model,
 * "Edit description…" edits a user model's description in place. Run via {@code mvn exec:exec}.
 */
public class ModelLibraryTestApp
{
	private static final String[] COLUMNS =
			{"Name", "ID", "Origin", "Format", "Size (bytes)", "Date Added", "Categories"};

	private ModelLibraryManager manager;
	private EntryTableModel tableModel;
	private JTable table;
	private JLabel status;
	private JFrame frame;

	private void start(JFrame frame) throws IOException
	{
		this.frame = frame;
		manager = new ModelLibraryManager(Files.createTempDirectory("rbxmodel-debug")
				.resolve(ModelLibraryManager.DEFAULT_LIBRARY_FILENAME));

		tableModel = new EntryTableModel();
		table = new JTable(tableModel);
		refresh();

		JButton addButton = new JButton("Add file…");
		addButton.addActionListener(e -> addSelected());

		JButton removeButton = new JButton("Remove");
		removeButton.addActionListener(e -> removeSelected());

		JButton editButton = new JButton("Edit description…");
		editButton.addActionListener(e -> editSelected());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(addButton);
		buttons.add(removeButton);
		buttons.add(editButton);

		status = new JLabel();

		JPanel root = new JPanel(new BorderLayout());
		root.add(buttons, BorderLayout.NORTH);
		root.add(new JScrollPane(table), BorderLayout.CENTER);
		root.add(status, BorderLayout.SOUTH);

		frame.setTitle("Model Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(900, 600));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private ModelEntry selectedEntry()
	{
		int row = table.getSelectedRow();
		return row < 0 ? null : tableModel.entryAt(table.convertRowIndexToModel(row));
	}

	private void addSelected()
	{
		JFileChooser chooser = new JFileChooser();
		chooser.setDialogTitle("Select a model file");
		if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION)
			return;

		File file = chooser.getSelectedFile();
		if (file == null)
			return;

		try
		{
			manager.addModel(file.toPath(), "", List.of());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to add model: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void removeSelected()
	{
		ModelEntry selected = selectedEntry();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.removeModel(selected.getModel().getId());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to remove model: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void editSelected()
	{
		ModelEntry selected = selectedEntry();
		if (selected == null || !selected.isMutable())
			return;

		RbxModel m = selected.getModel();
		String result = JOptionPane.showInputDialog(table, m.getDisplayName() + " — description:",
				m.getDescription() == null ? "" : m.getDescription());
		if (result == null)
			return;

		try
		{
			manager.updateMetadata(m.getId(), m.getDisplayName(), result, m.getCategories());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to update model: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void refresh()
	{
		tableModel.setEntries(manager.getEntries());
		if (status != null)
		{
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == ModelOrigin.USER).count();
			status.setText(manager.getEntries().size() + " models loaded (" + user + " user-added)");
		}
	}

	private static final class EntryTableModel extends AbstractTableModel
	{
		private List<ModelEntry> entries = List.of();

		void setEntries(List<ModelEntry> entries)
		{
			this.entries = entries;
			fireTableDataChanged();
		}

		ModelEntry entryAt(int row)
		{
			return entries.get(row);
		}

		@Override public int getRowCount() { return entries.size(); }
		@Override public int getColumnCount() { return COLUMNS.length; }
		@Override public String getColumnName(int column) { return COLUMNS[column]; }

		@Override
		public Class<?> getColumnClass(int columnIndex)
		{
			return columnIndex == 4 ? Long.class : String.class;
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			RbxModel m = entries.get(rowIndex).getModel();
			return switch (columnIndex)
			{
				case 0 -> m.getDisplayName();
				case 1 -> m.getId();
				case 2 -> entries.get(rowIndex).getOrigin().name();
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
			try
			{
				new ModelLibraryTestApp().start(frame);
			}
			catch (IOException ex)
			{
				throw new RuntimeException(ex);
			}
		});
	}
}
