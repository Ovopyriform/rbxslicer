package org.rbxslicer.macro.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Function;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.macro.MacroNotFoundException;
import org.rbxslicer.macro.MacroRequest;
import org.rbxslicer.macro.MacroResolver;
import org.rbxslicer.macro.MacroVariant;
import org.rbxslicer.macro.NozzleUse;
import org.rbxslicer.macro.SafetyMode;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for browsing the bundled macro set and exercising resolution + expansion: pick a
 * base macro name, a printer type, a head type, nozzle usage, and a safety mode, then resolve and
 * expand to see the exact GCode a real print would inline. Read-only — there is nothing to save
 * or delete. Run via {@code mvn exec:exec}.
 */
public class MacroLibraryTestApp
{
	/** Combo entry meaning "no printer type" (null — the base macro directory). */
	private static final String NO_PRINTER_TYPE = "(base)";
	/** Combo entry meaning "no head type" (null — the expander substitutes its default head). */
	private static final String NO_HEAD_TYPE = "(default)";

	private static final String[] COLUMNS =
			{"Printer", "Base Name", "Head", "Nozzle", "Safety", "Resource Path"};

	private MacroLibrary library;
	private MacroExpander expander;
	private MacroResolver resolver;
	private VariantTableModel tableModel;
	private JTable table;
	private JComboBox<String> baseNameBox;
	private JComboBox<String> printerTypeBox;
	private JComboBox<String> headTypeBox;
	private JCheckBox nozzle0Box;
	private JCheckBox nozzle1Box;
	private JCheckBox safetyOffBox;
	private JTextArea output;
	private JLabel status;

	private void start(JFrame frame)
	{
		BeanScope beanScope = BeanScope.builder().build();
		library = beanScope.get(MacroLibrary.class);
		expander = beanScope.get(MacroExpander.class);
		resolver = new MacroResolver(library);

		tableModel = new VariantTableModel();
		table = new JTable(tableModel);
		tableModel.setVariants(library.getAll());

		List<MacroVariant> variants = library.getAll();
		baseNameBox = comboOf(variants, null, MacroVariant::baseName);
		baseNameBox.setSelectedItem("before_print");
		printerTypeBox = comboOf(variants, NO_PRINTER_TYPE, MacroVariant::printerTypeCode);
		printerTypeBox.setSelectedItem("RBX10");
		headTypeBox = comboOf(variants, NO_HEAD_TYPE, MacroVariant::headTypeCode);
		headTypeBox.setSelectedItem("RBXDV-S1");
		nozzle0Box = new JCheckBox("Nozzle 0");
		nozzle1Box = new JCheckBox("Nozzle 1");
		safetyOffBox = new JCheckBox("Safeties off", true);

		JButton expandButton = new JButton("Resolve & Expand");
		expandButton.addActionListener(e -> expandSelected());

		JPanel fields = new JPanel(new GridLayout(2, 1));
		JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		row1.add(new JLabel("Base name:"));
		row1.add(baseNameBox);
		row1.add(new JLabel("Printer type:"));
		row1.add(printerTypeBox);
		row1.add(new JLabel("Head type:"));
		row1.add(headTypeBox);
		JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		row2.add(nozzle0Box);
		row2.add(nozzle1Box);
		row2.add(safetyOffBox);
		row2.add(expandButton);
		fields.add(row1);
		fields.add(row2);

		output = new JTextArea();
		output.setEditable(false);
		output.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));

		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
				new JScrollPane(table), new JScrollPane(output));
		split.setResizeWeight(0.4);

		status = new JLabel();
		refreshStatus();

		JPanel root = new JPanel(new BorderLayout());
		root.add(fields, BorderLayout.NORTH);
		root.add(split, BorderLayout.CENTER);
		root.add(status, BorderLayout.SOUTH);

		frame.setTitle("Macro Library — Debug");
		frame.setContentPane(root);
		frame.setPreferredSize(new Dimension(900, 600));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private void expandSelected()
	{
		String baseName = (String) baseNameBox.getSelectedItem();
		String printerTypeCode = placeholderToNull((String) printerTypeBox.getSelectedItem(), NO_PRINTER_TYPE);
		String headTypeCode = placeholderToNull((String) headTypeBox.getSelectedItem(), NO_HEAD_TYPE);

		try
		{
			highlightResolved(baseName, printerTypeCode, headTypeCode);
			List<String> lines = expander.expand(baseName, printerTypeCode, headTypeCode,
					nozzle0Box.isSelected(), nozzle1Box.isSelected(), !safetyOffBox.isSelected());
			output.setText(String.join("\n", lines));
			output.setCaretPosition(0);
		}
		catch (MacroNotFoundException ex)
		{
			JOptionPane.showMessageDialog(table, ex.getMessage(), "Macro not found", JOptionPane.ERROR_MESSAGE);
		}
	}

	/**
	 * Selects the table row of the variant the top-level macro resolves to. Mirrors
	 * {@code MacroExpander}'s private request construction (default head, nozzle flags ignored
	 * without a head, safeties-off only when requested). Clears the selection if nothing resolves.
	 */
	private void highlightResolved(String baseName, String printerTypeCode, String headTypeCode)
	{
		NozzleUse nozzleUse = null;
		if (headTypeCode != null)
		{
			boolean n0 = nozzle0Box.isSelected();
			boolean n1 = nozzle1Box.isSelected();
			nozzleUse = n0 && n1 ? NozzleUse.BOTH : n0 ? NozzleUse.NOZZLE_0 : n1 ? NozzleUse.NOZZLE_1 : null;
		}
		SafetyMode safetyMode = safetyOffBox.isSelected() ? SafetyMode.SAFETIES_OFF : null;
		MacroRequest request = new MacroRequest(printerTypeCode,
				headTypeCode != null ? headTypeCode : MacroRequest.DEFAULT_HEAD_TYPE_CODE, nozzleUse, safetyMode);

		table.clearSelection();
		int row = tableModel.indexOf(resolver.resolve(request, baseName));
		if (row < 0)
			return;
		table.setRowSelectionInterval(row, row);
		table.scrollRectToVisible(table.getCellRect(row, 0, true));
	}

	private static String placeholderToNull(String selected, String placeholder)
	{
		return placeholder.equals(selected) ? null : selected;
	}

	/** Combo of the sorted distinct non-null values of {@code field}, optionally led by a placeholder. */
	private static JComboBox<String> comboOf(List<MacroVariant> variants, String placeholder,
			Function<MacroVariant, String> field)
	{
		TreeSet<String> values = new TreeSet<>();
		for (MacroVariant v : variants)
		{
			String value = field.apply(v);
			if (value != null)
				values.add(value);
		}
		List<String> items = new ArrayList<>();
		if (placeholder != null)
			items.add(placeholder);
		items.addAll(values);
		return new JComboBox<>(items.toArray(new String[0]));
	}

	private void refreshStatus()
	{
		status.setText(library.getAll().size() + " bundled macro variants loaded");
	}

	private static final class VariantTableModel extends AbstractTableModel
	{
		private List<MacroVariant> variants = List.of();

		void setVariants(List<MacroVariant> variants)
		{
			this.variants = variants;
			fireTableDataChanged();
		}

		int indexOf(MacroVariant variant)
		{
			return variants.indexOf(variant);
		}

		@Override public int getRowCount() { return variants.size(); }
		@Override public int getColumnCount() { return COLUMNS.length; }
		@Override public String getColumnName(int column) { return COLUMNS[column]; }

		@Override
		public Object getValueAt(int rowIndex, int columnIndex)
		{
			MacroVariant v = variants.get(rowIndex);
			return switch (columnIndex)
			{
				case 0 -> v.printerTypeCode();
				case 1 -> v.baseName();
				case 2 -> v.headTypeCode();
				case 3 -> v.nozzleUse() == null ? null : v.nozzleUse().getCode();
				case 4 -> v.safetyMode() == null ? null : v.safetyMode().getCode();
				case 5 -> v.resourcePath();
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
			new MacroLibraryTestApp().start(frame);
		});
	}
}
