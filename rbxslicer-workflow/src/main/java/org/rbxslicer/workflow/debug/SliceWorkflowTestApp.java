package org.rbxslicer.workflow.debug;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Executors;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.rbxslicer.curaengine.CuraEngineDistribution;
import org.rbxslicer.curaengine.CuraEngineManifest;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.api.IProjectReader;
import org.rbxslicer.workflow.PrintContext;
import org.rbxslicer.workflow.SliceJob;
import org.rbxslicer.workflow.SliceOutcome;
import org.rbxslicer.workflow.SliceWorkflow;

import io.avaje.inject.BeanScope;

/**
 * Swing debug harness: opens a real {@code .rbxproj}, picks a printer/head/material combination
 * from the bundled default libraries (no live printer/comms needed — see
 * {@link PrintContext}'s own constructor, used directly here rather than
 * {@link PrintContext#fromRegisteredPrinter}), and runs the full {@link SliceWorkflow} (a
 * container-managed singleton — see {@code WorkflowInjectFactory}) against a real
 * {@code ArcusSliceEngine} if {@link CuraEngineDistribution#isAvailable()}. {@code mvn exec:exec}.
 */
public final class SliceWorkflowTestApp
{
	public static void main(String[] args)
	{
		SwingUtilities.invokeLater(SliceWorkflowTestApp::createAndShow);
	}

	private static void createAndShow()
	{
		JFrame frame = new JFrame("rbxslicer-workflow debug");
		frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

		BeanScope beanScope = BeanScope.builder().build();
		PrinterDefinitionLibrary printerLibrary = beanScope.get(PrinterDefinitionLibrary.class);
		PrintHeadLibraryManager headLibrary = beanScope.get(PrintHeadLibraryManager.class);
		MaterialLibraryManager materialLibrary = beanScope.get(MaterialLibraryManager.class);
		IProjectReader projectReader = beanScope.get(IProjectReader.class);
		SliceWorkflow workflow = beanScope.get(SliceWorkflow.class);

		JComboBox<RbxPrinter> printerCombo = new JComboBox<>(printerLibrary.getAll().toArray(new RbxPrinter[0]));
		JComboBox<RbxPrintHead> headCombo = new JComboBox<>(headLibrary.getPrintHeads().toArray(new RbxPrintHead[0]));
		JComboBox<RbxMaterial> material0Combo = new JComboBox<>(materialLibrary.getMaterials().toArray(new RbxMaterial[0]));
		JComboBox<RbxMaterial> material1Combo = new JComboBox<>(materialLibrary.getMaterials().toArray(new RbxMaterial[0]));

		JButton chooseProjectButton = new JButton("Choose .rbxproj...");
		JButton sliceButton = new JButton("Slice");
		JProgressBar progressBar = new JProgressBar(0, 100);
		JTextArea log = new JTextArea(20, 70);
		log.setEditable(false);

		JPanel controls = new JPanel(new GridLayout(0, 2));
		controls.add(new javax.swing.JLabel("Printer:"));
		controls.add(printerCombo);
		controls.add(new javax.swing.JLabel("Head:"));
		controls.add(headCombo);
		controls.add(new javax.swing.JLabel("Material (extruder 0 / E):"));
		controls.add(material0Combo);
		controls.add(new javax.swing.JLabel("Material (extruder 1 / D):"));
		controls.add(material1Combo);
		controls.add(chooseProjectButton);
		controls.add(sliceButton);

		JPanel root = new JPanel(new BorderLayout());
		root.add(controls, BorderLayout.NORTH);
		root.add(new JScrollPane(log), BorderLayout.CENTER);
		root.add(progressBar, BorderLayout.SOUTH);
		frame.setContentPane(root);
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);

		File[] chosenProject = new File[1];
		chooseProjectButton.addActionListener(e ->
		{
			JFileChooser chooser = new JFileChooser();
			if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION)
			{
				chosenProject[0] = chooser.getSelectedFile();
				log.append("Selected: " + chosenProject[0] + "\n");
			}
		});

		sliceButton.addActionListener(e ->
		{
			if (chosenProject[0] == null)
			{
				log.append("Choose a .rbxproj file first.\n");
				return;
			}

			Executors.newSingleThreadExecutor().submit(() -> runSlice(
					chosenProject[0].toPath(), (RbxPrinter) printerCombo.getSelectedItem(),
					(RbxPrintHead) headCombo.getSelectedItem(), (RbxMaterial) material0Combo.getSelectedItem(),
					(RbxMaterial) material1Combo.getSelectedItem(), log, progressBar, projectReader, workflow));
		});
	}

	private static void runSlice(Path rbxprojPath, RbxPrinter printer, RbxPrintHead head, RbxMaterial material0,
			RbxMaterial material1, JTextArea log, JProgressBar progressBar, IProjectReader reader,
			SliceWorkflow workflow)
	{
		try
		{
			append(log, "Opening " + rbxprojPath + " ...");
			IProject project = reader.read(rbxprojPath);
			if (project == null)
			{
				append(log, "Failed to read project.");
				return;
			}

			PrintContext printContext = new PrintContext(printer.getId(), printer, head,
					List.of(material0, material1), true, head.getNozzles().size() > 1, false);

			if (!CuraEngineDistribution.isAvailable())
			{
				append(log, "No CuraEngine natives on the classpath — add a rbxslicer-curaengine natives-<classifier> dependency to slice for real.");
				return;
			}
			CuraEngineManifest manifest = CuraEngineDistribution.manifest();
			append(log, "Using CuraEngine " + manifest.version() + " (" + manifest.classifier() + ")");

			SliceJob job = new SliceJob(project, rbxprojPath, printContext, java.nio.file.Files.createTempDirectory("rbxslicer-workflow-debug"), true);

			SliceOutcome outcome = workflow.run(job, () -> false, percent -> {
				int value = (int) Math.round(percent * 100);
				SwingUtilities.invokeLater(() -> progressBar.setValue(value));
			});

			append(log, "Outcome: " + outcome.status() + " — " + outcome.message());
			if (outcome.roboxiserResult() != null)
				append(log, "RoboxiserResult.isSuccess() = " + outcome.roboxiserResult().isSuccess());
		}
		catch (Exception ex)
		{
			append(log, "Failed: " + ex);
		}
	}

	private static void append(JTextArea log, String line)
	{
		SwingUtilities.invokeLater(() -> log.append(line + "\n"));
	}
}
