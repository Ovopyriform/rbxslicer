package org.rbxslicer.printhead.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.printhead.PrintHeadEntry;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.PrintHeadOrigin;
import org.rbxslicer.printhead.RbxPrintHead;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for browsing the loaded print head library, and exercising the override/reset
 * feature: "Save as override" writes an edited copy of the selected head back with the same id
 * (shadowing a default), "Reset / delete" removes the user file behind the selection. Run via
 * {@code mvn exec:exec}.
 */
public class PrintHeadLibraryTestApp
{
	private static final String[] COLUMNS =
			{"Name", "ID", "Type", "Valves", "Origin", "Nozzles", "Z Reduction (mm)"};

	private PrintHeadLibraryManager manager;
	private EntryTableModel tableModel;
	private JTable table;
	private JLabel status;

	private void start(JFrame frame) throws IOException
	{
		// Bean-provided manager reads/writes rbxslicer.userdir.printheads (default
		// ~/.rbxslicer/printheads) — see PrintHeadInjectFactory. Override with
		// -Drbxslicer.userdir.printheads=<path> to point this harness at a scratch directory.
		manager = BeanScope.builder().build().get(PrintHeadLibraryManager.class);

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

		frame.setTitle("Print Head Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(900, 600));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private PrintHeadEntry selectedEntry()
	{
		int row = table.getSelectedRow();
		return row < 0 ? null : tableModel.entryAt(table.convertRowIndexToModel(row));
	}

	private void saveOverrideOfSelected()
	{
		PrintHeadEntry selected = selectedEntry();
		if (selected == null)
			return;

		RbxPrintHead h = selected.getHead();
		RbxPrintHead edited = new RbxPrintHead(h.getId(), h.getName() + " (edited)", h.getDescription(), h.getType(),
				h.getValves(), h.isHardened(), h.getZReductionMm() + 0.1f, h.getNozzleHeaters(), h.getNozzles());

		try
		{
			manager.saveUserPrintHead(edited);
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
		PrintHeadEntry selected = selectedEntry();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.deleteUserPrintHead(selected.getHead().getId());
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
		PrintHeadEntry selected = selectedEntry();
		if (selected == null)
			return;

		try
		{
			manager.copyPrintHead(selected.getHead());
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
			long overridden = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintHeadOrigin.OVERRIDDEN).count();
			long user = manager.getEntries().stream().filter(e -> e.getOrigin() == PrintHeadOrigin.USER).count();
			status.setText(manager.getEntries().size() + " print heads loaded ("
					+ overridden + " overridden, " + user + " user-only)");
		}
	}

	private static final class EntryTableModel extends AbstractTableModel
	{
		private List<PrintHeadEntry> entries = List.of();

		void setEntries(List<PrintHeadEntry> entries)
		{
			this.entries = entries;
			fireTableDataChanged();
		}

		PrintHeadEntry entryAt(int row)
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
				case 5 -> Integer.class;
				case 6 -> Float.class;
				default -> String.class;
			};
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			RbxPrintHead h = entries.get(rowIndex).getHead();
			return switch (columnIndex)
			{
				case 0 -> h.getName();
				case 1 -> h.getId();
				case 2 -> h.getType().name();
				case 3 -> h.getValves().name();
				case 4 -> entries.get(rowIndex).getOrigin().name();
				case 5 -> h.getNozzles().size();
				case 6 -> h.getZReductionMm();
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
				new PrintHeadLibraryTestApp().start(frame);
			}
			catch (IOException ex)
			{
				throw new RuntimeException(ex);
			}
		});
	}
}
