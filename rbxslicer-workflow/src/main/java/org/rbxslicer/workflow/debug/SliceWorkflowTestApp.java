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
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.mesh.project.MeshProjectFactory;
import org.rbxslicer.mesh.project.StlModelLoader;
import org.rbxslicer.printer.definition.PrinterDefinitionLibrary;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.workflow.ArcusSliceEngine;
import org.rbxslicer.workflow.ISliceEngine;
import org.rbxslicer.workflow.PrintContext;
import org.rbxslicer.workflow.SliceJob;
import org.rbxslicer.workflow.SliceOutcome;
import org.rbxslicer.workflow.SliceWorkflow;
import org.rbxslicer.workflow.postprocess.PostProcessorFactory;

/**
 * Swing debug harness: opens a real {@code .rbxproj}, picks a printer/head/material combination
 * from the bundled default libraries (no live printer/comms needed — see
 * {@link PrintContext}'s own constructor, used directly here rather than
 * {@link PrintContext#fromRegisteredPrinter}), and runs the full {@link SliceWorkflow} against a
 * real {@link ArcusSliceEngine} if {@link CuraEngineDistribution#isAvailable()}. {@code mvn exec:exec}.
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

		PrinterDefinitionLibrary printerLibrary = new PrinterDefinitionLibrary();
		PrintHeadLibraryManager headLibrary = new PrintHeadLibraryManager(null);
		MaterialLibraryManager materialLibrary = new MaterialLibraryManager(null);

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
					(RbxMaterial) material1Combo.getSelectedItem(), log, progressBar));
		});
	}

	private static void runSlice(Path rbxprojPath, RbxPrinter printer, RbxPrintHead head, RbxMaterial material0,
			RbxMaterial material1, JTextArea log, JProgressBar progressBar)
	{
		try
		{
			append(log, "Opening " + rbxprojPath + " ...");
			RbxprojReader reader = new RbxprojReader(new MeshProjectFactory(), List.of(new StlModelLoader()), rbxprojPath.getParent());
			IProject project = reader.read(rbxprojPath);
			if (project == null)
			{
				append(log, "Failed to read project.");
				return;
			}

			PrintContext printContext = new PrintContext(printer.getId(), printer, head,
					List.of(material0, material1), true, head.getNozzles().size() > 1, false);

			PrintProfileLibraryManager profileLibrary = new PrintProfileLibraryManager(null);
			PostProcessorFactory postProcessorFactory = new PostProcessorFactory(new MacroLibrary());

			ISliceEngine engine;
			CuraEngineManifest manifest = null;
			if (CuraEngineDistribution.isAvailable())
			{
				engine = ArcusSliceEngine.resolveDefault();
				manifest = CuraEngineDistribution.manifest();
				append(log, "Using CuraEngine " + manifest.version() + " (" + manifest.classifier() + ")");
			}
			else
			{
				append(log, "No CuraEngine natives on the classpath — add a rbxslicer-curaengine natives-<classifier> dependency to slice for real.");
				return;
			}

			SliceWorkflow workflow = new SliceWorkflow(profileLibrary, postProcessorFactory, engine, manifest);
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
