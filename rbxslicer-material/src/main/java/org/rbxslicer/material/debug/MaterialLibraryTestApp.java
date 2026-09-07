package org.rbxslicer.material.debug;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.material.MaterialEntry;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialOrigin;
import org.rbxslicer.material.RbxMaterial;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for browsing the loaded material library, and exercising the override/reset
 * feature: "Save as override" writes an edited copy of the selected material back with the same
 * id (shadowing a default), "Reset / delete" removes the user file behind the selection. Also
 * exercises favourites: a "Fav" column, a "Toggle favourite" button, and a "Show favourites only"
 * filter. Run via {@code mvn exec:exec}.
 */
public class MaterialLibraryTestApp
{
	private static final String[] COLUMNS =
			{"Fav", "Name", "Material", "ID", "Origin", "Colour", "Nozzle °C", "Bed °C"};

	private MaterialLibraryManager manager;
	private EntryTableModel tableModel;
	private JTable table;
	private JCheckBox favouritesOnlyCheckbox;
	private JLabel status;

	private void start(JFrame frame) throws IOException
	{
		// Bean-provided manager reads/writes rbxslicer.userdir.materials (default
		// ~/.rbxslicer/materials) — see MaterialInjectFactory. Override with
		// -Drbxslicer.userdir.materials=<path> to point this harness at a scratch directory.
		manager = BeanScope.builder().build().get(MaterialLibraryManager.class);

		tableModel = new EntryTableModel();
		table = new JTable(tableModel);
		table.setDefaultRenderer(Color.class, new ColourSwatchRenderer());

		JButton saveOverrideButton = new JButton("Save as override");
		saveOverrideButton.addActionListener(e -> saveOverrideOfSelected());

		JButton resetButton = new JButton("Reset / delete");
		resetButton.addActionListener(e -> resetSelected());

		JButton copyButton = new JButton("Copy");
		copyButton.addActionListener(e -> copySelected());

		JButton toggleFavouriteButton = new JButton("Toggle favourite");
		toggleFavouriteButton.addActionListener(e -> toggleSelectedFavourite());

		favouritesOnlyCheckbox = new JCheckBox("Show favourites only");
		favouritesOnlyCheckbox.addActionListener(e -> refresh());

		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		buttons.add(saveOverrideButton);
		buttons.add(resetButton);
		buttons.add(copyButton);
		buttons.add(toggleFavouriteButton);
		buttons.add(favouritesOnlyCheckbox);

		status = new JLabel();
		refresh(); // after every widget refresh() reads (favouritesOnlyCheckbox, status) is built

		JPanel root = new JPanel(new BorderLayout());
		root.add(buttons, BorderLayout.NORTH);
		root.add(new JScrollPane(table), BorderLayout.CENTER);
		root.add(status, BorderLayout.SOUTH);

		frame.setTitle("Material Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(900, 600));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private MaterialEntry selectedEntry()
	{
		int row = table.getSelectedRow();
		return row < 0 ? null : tableModel.entryAt(table.convertRowIndexToModel(row));
	}

	private void saveOverrideOfSelected()
	{
		MaterialEntry selected = selectedEntry();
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
			JOptionPane.showMessageDialog(table, "Failed to save override: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void resetSelected()
	{
		MaterialEntry selected = selectedEntry();
		if (selected == null || !selected.isDeletable())
			return;

		try
		{
			manager.deleteUserMaterial(selected.getMaterial().getId());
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
		MaterialEntry selected = selectedEntry();
		if (selected == null)
			return;

		try
		{
			manager.copyMaterial(selected.getMaterial());
			refresh();
		}
		catch (IOException ex)
		{
			JOptionPane.showMessageDialog(table, "Failed to copy: " + ex.getMessage(),
					"Error", JOptionPane.ERROR_MESSAGE);
		}
	}

	private void toggleSelectedFavourite()
	{
		MaterialEntry selected = selectedEntry();
		if (selected == null)
			return;

		String id = selected.getMaterial().getId();
		manager.setFavourite(id, !manager.isFavourite(id));
		refresh();
	}

	private void refresh()
	{
		List<MaterialEntry> all = manager.getEntries();
		List<MaterialEntry> shown = favouritesOnlyCheckbox.isSelected()
				? all.stream().filter(e -> manager.isFavourite(e.getMaterial().getId())).toList()
				: all;

		tableModel.setEntries(shown, manager);

		long overridden = all.stream().filter(e -> e.getOrigin() == MaterialOrigin.OVERRIDDEN).count();
		long user = all.stream().filter(e -> e.getOrigin() == MaterialOrigin.USER).count();
		status.setText(shown.size() + " of " + all.size() + " materials shown ("
				+ overridden + " overridden, " + user + " user-only, "
				+ manager.getFavourites().size() + " favourited)");
	}

	private static final class EntryTableModel extends AbstractTableModel
	{
		private List<MaterialEntry> entries = List.of();
		private MaterialLibraryManager manager;

		void setEntries(List<MaterialEntry> entries, MaterialLibraryManager manager)
		{
			this.entries = entries;
			this.manager = manager;
			fireTableDataChanged();
		}

		MaterialEntry entryAt(int row)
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
				case 0 -> Boolean.class;
				case 5 -> Color.class;
				case 6, 7 -> Integer.class;
				default -> String.class;
			};
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			RbxMaterial m = entries.get(rowIndex).getMaterial();
			return switch (columnIndex)
			{
				case 0 -> manager.isFavourite(m.getId());
				case 1 -> m.getName();
				case 2 -> m.getMaterial().getFriendlyName();
				case 3 -> m.getId();
				case 4 -> entries.get(rowIndex).getOrigin().name();
				case 5 -> swatchColour(m.getDisplayColourHex());
				case 6 -> m.getNozzleTemperatureC();
				case 7 -> m.getBedTemperatureC();
				default -> null;
			};
		}

		private static Color swatchColour(String hex)
		{
			try { return Color.decode("#" + hex); }
			catch (NumberFormatException ex) { return null; }
		}
	}

	/** Paints a solid colour swatch cell; a {@code null} value (unparsable colour) renders blank. */
	private static final class ColourSwatchRenderer extends JPanel implements javax.swing.table.TableCellRenderer
	{
		@Override
		public java.awt.Component getTableCellRendererComponent(JTable tbl, Object value, boolean isSelected,
				boolean hasFocus, int row, int column)
		{
			setBackground(value instanceof Color c ? c : tbl.getBackground());
			setOpaque(true);
			return this;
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
				new MaterialLibraryTestApp().start(frame);
			}
			catch (IOException ex)
			{
				throw new RuntimeException(ex);
			}
		});
	}
}
