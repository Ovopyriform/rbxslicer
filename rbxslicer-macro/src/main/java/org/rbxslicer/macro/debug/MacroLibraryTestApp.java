package org.rbxslicer.macro.debug;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.macro.MacroNotFoundException;
import org.rbxslicer.macro.MacroVariant;

import io.avaje.inject.BeanScope;

/**
 * Debug harness for browsing the bundled macro set and exercising resolution + expansion: pick a
 * base macro name, a printer type, a head type, nozzle usage, and a safety mode, then resolve and
 * expand to see the exact GCode a real print would inline. Read-only — there is nothing to save
 * or delete. Run via {@code mvn exec:exec}.
 */
public class MacroLibraryTestApp
{
	private static final String[] COLUMNS =
			{"Printer", "Base Name", "Head", "Nozzle", "Safety", "Resource Path"};

	private MacroLibrary library;
	private MacroExpander expander;
	private VariantTableModel tableModel;
	private JTable table;
	private JTextField baseNameField;
	private JTextField printerTypeField;
	private JTextField headTypeField;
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

		tableModel = new VariantTableModel();
		table = new JTable(tableModel);
		tableModel.setVariants(library.getAll());

		baseNameField = new JTextField("before_print", 16);
		printerTypeField = new JTextField("RBX10", 6);
		headTypeField = new JTextField("RBXDV-S1", 10);
		nozzle0Box = new JCheckBox("Nozzle 0");
		nozzle1Box = new JCheckBox("Nozzle 1");
		safetyOffBox = new JCheckBox("Safeties off", true);

		JButton expandButton = new JButton("Resolve & Expand");
		expandButton.addActionListener(e -> expandSelected());

		JPanel fields = new JPanel(new GridLayout(2, 1));
		JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		row1.add(new JLabel("Base name:"));
		row1.add(baseNameField);
		row1.add(new JLabel("Printer type:"));
		row1.add(printerTypeField);
		row1.add(new JLabel("Head type:"));
		row1.add(headTypeField);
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
		String baseName = baseNameField.getText().trim();
		String printerTypeCode = blankToNull(printerTypeField.getText());
		String headTypeCode = blankToNull(headTypeField.getText());

		try
		{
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

	private static String blankToNull(String text)
	{
		String trimmed = text.trim();
		return trimmed.isEmpty() ? null : trimmed;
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
