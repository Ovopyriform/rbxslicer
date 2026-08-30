package org.rbxslicer.printprofile.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.printprofile.PrintProfileEntry;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.PrintProfileOrigin;
import org.rbxslicer.printprofile.RbxPrintProfile;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for browsing the loaded print profile library, and exercising the
 * override/reset feature: "Save as override" writes an edited copy of the selected profile back
 * with the same {@code (headType, id)} (shadowing a default), "Reset / delete" removes the user
 * file behind the selection. Run via {@code mvn exec:exec}.
 */
public class PrintProfileLibraryTestApp
{
	private static final String[] COLUMNS = {"Head Type", "ID", "Name", "Origin", "Settings", "Extruders"};

	private PrintProfileLibraryManager manager;
	private EntryTableModel tableModel;
	private JTable table;
	private JLabel status;

	private void start(JFrame frame) throws IOException
	{
		// Bean-provided manager reads/writes rbxslicer.userdir.printprofiles (default
		// ~/.rbxslicer/printprofiles) — see PrintProfileInjectFactory. Override with
		// -Drbxslicer.userdir.printprofiles=<path> to point this harness at a scratch directory.
		manager = BeanScope.builder().build().get(PrintProfileLibraryManager.class);

		tableModel = new EntryTableModel();
		table = new JTable(tableModel);
		refresh();

		JButton saveOverrideButton = new JButton("Save as override");
		saveOverrideButton.addActionListener(e -> saveOverrideOfSelected());

		JButton resetButton = new JButton("Reset / delete");
		resetButton.addActionListener(e -> resetSelected());

		JButton copyButton = new JButton("Copy");
		copyButton.addActionListener(e -> copySelected());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(saveOverrideButton);
		buttons.add(resetButton);
		buttons.add(copyButton);

		status = new JLabel();

		JPanel root = new JPanel(new BorderLayout());
		root.add(buttons, BorderLayout.NORTH);
		root.add(new JScrollPane(table), BorderLayout.CENTER);
		root.add(status, BorderLayout.SOUTH);

		frame.setTitle("Print Profile Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(900, 600));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private PrintProfileEntry selectedEntry()
	{
		int row = table.getSelectedRow();
		return row < 0 ? null : tableModel.entryAt(table.convertRowIndexToModel(row));
	}

	private void saveOverrideOfSelected()
	{
		PrintProfileEntry selected = selectedEntry();
		if (selected == null)
			return;

		RbxPrintProfile p = selected.getProfile();
		Map<String, Object> editedSettings = new LinkedHashMap<>(p.getSettings());
		if (editedSettings.get("layer_height") instanceof Number layerHeight)
			editedSettings.put("layer_height", layerHeight.doubleValue() + 0.01);

		RbxPrintProfile edited = new RbxPrintProfile(p.getId(), p.getName() + " (edited)", p.getHeadType(),
				editedSettings, p.getExtruderSettings(), p.getRoboxSettings());

		try
		{
			manager.saveUserProfile(edited);
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to save override: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void resetSelected()
	{
		PrintProfileEntry selected = selectedEntry();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.deleteUserProfile(selected.getProfile().getHeadType(), selected.getProfile().getId());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to delete: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void copySelected()
	{
		PrintProfileEntry selected = selectedEntry();
		if (selected == null)
			return;

		try
		{
			manager.copyProfile(selected.getProfile());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to copy: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void refresh()
	{
		tableModel.setEntries(manager.getEntries());
		if (status != null)
		{
			long overridden = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintProfileOrigin.OVERRIDDEN).count();
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintProfileOrigin.USER).count();
			status.setText(manager.getEntries().size() + " print profiles loaded ("
					+ overridden + " overridden, " + user + " user-only)");
		}
	}

	private static final class EntryTableModel extends AbstractTableModel
	{
		private List<PrintProfileEntry> entries = List.of();

		void setEntries(List<PrintProfileEntry> entries)
		{
			this.entries = entries;
			fireTableDataChanged();
		}

		PrintProfileEntry entryAt(int row)
		{
			return entries.get(row);
		}

		@Override public int getRowCount() { return entries.size(); }
		@Override public int getColumnCount() { return COLUMNS.length; }
		@Override public String getColumnName(int column) { return COLUMNS[column]; }

		@Override
		public Class<?> getColumnClass(int columnIndex)
		{
			return switch (columnIndex)
			{
				case 4, 5 -> Integer.class;
				default -> String.class;
			};
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			RbxPrintProfile p = entries.get(rowIndex).getProfile();
			return switch (columnIndex)
			{
				case 0 -> p.getHeadType();
				case 1 -> p.getId();
				case 2 -> p.getName();
				case 3 -> entries.get(rowIndex).getOrigin().name();
				case 4 -> p.getSettings().size();
				case 5 -> p.getExtruderSettings().size();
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
				new PrintProfileLibraryTestApp().start(frame);
			}
			catch (IOException ex)
			{
				throw new RuntimeException(ex);
			}
		});
	}
}
