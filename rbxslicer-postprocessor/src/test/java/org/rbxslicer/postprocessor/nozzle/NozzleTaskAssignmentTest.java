package org.rbxslicer.postprocessor.nozzle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.SupportInterfaceSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.settings.NozzleSettings;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;

/**
 * Ported behaviourally from the legacy {@code NozzleManagementUtilities}' section→nozzle
 * dispatch (no direct legacy test suite existed for this method — {@code
 * NodeManagementUtilitiesTestIgnore}/{@code NozzleAssignmentUtilitiesTestIgnore} don't cover it).
 */
class NozzleTaskAssignmentTest
{
	private static PostProcessorSettings settings(int fillNozzle, int perimeterNozzle, int supportNozzle, int supportInterfaceNozzle)
	{
		return new PostProcessorSettings(
				2, 0.4f, 0, fillNozzle, perimeterNozzle, supportNozzle, supportInterfaceNozzle, false, false, false, 0.2f, 5,
				List.of(new NozzleSettings(0.8f, 0.5f), new NozzleSettings(0.8f, 0.5f)),
				Optional.empty(), Optional.empty());
	}

	private static List<NozzleProxy> proxies()
	{
		NozzleProxy nozzle0 = new NozzleProxy(new NozzleSettings(0.8f, 0.5f));
		nozzle0.setNozzleReferenceNumber(0);
		NozzleProxy nozzle1 = new NozzleProxy(new NozzleSettings(0.8f, 0.5f));
		nozzle1.setNozzleReferenceNumber(1);
		return List.of(nozzle0, nozzle1);
	}

	@Test
	void chooseNozzleProxyByTask_perimeterSection_usesPerimeterNozzle() throws UnableToFindSectionNodeException
	{
		LayerNode layer = new LayerNode();
		OuterPerimeterSectionNode outer = new OuterPerimeterSectionNode();
		ExtrusionNode e = new ExtrusionNode();
		outer.addChildAtEnd(e);
		layer.addChildAtEnd(outer);

		NozzleTaskAssignment taskAssignment = new NozzleTaskAssignment(proxies(), settings(0, 1, 0, 0));

		assertThat(taskAssignment.chooseNozzleProxyByTask(e).getNozzleReferenceNumber()).isEqualTo(1);
	}

	@Test
	void chooseNozzleProxyByTask_supportInterfaceSection_usesSupportInterfaceNozzle() throws UnableToFindSectionNodeException
	{
		LayerNode layer = new LayerNode();
		SupportInterfaceSectionNode supportInterface = new SupportInterfaceSectionNode();
		ExtrusionNode e = new ExtrusionNode();
		supportInterface.addChildAtEnd(e);
		layer.addChildAtEnd(supportInterface);

		NozzleTaskAssignment taskAssignment = new NozzleTaskAssignment(proxies(), settings(0, 0, 0, 1));

		assertThat(taskAssignment.chooseNozzleProxyByTask(e).getNozzleReferenceNumber()).isEqualTo(1);
	}

	@Test
	void chooseNozzleProxyByTask_supportSection_usesSupportNozzle() throws UnableToFindSectionNodeException
	{
		LayerNode layer = new LayerNode();
		SupportSectionNode support = new SupportSectionNode();
		ExtrusionNode e = new ExtrusionNode();
		support.addChildAtEnd(e);
		layer.addChildAtEnd(support);

		NozzleTaskAssignment taskAssignment = new NozzleTaskAssignment(proxies(), settings(0, 0, 1, 0));

		assertThat(taskAssignment.chooseNozzleProxyByTask(e).getNozzleReferenceNumber()).isEqualTo(1);
	}

	@Test
	void chooseNozzleProxyByTask_fillSection_usesFillNozzle() throws UnableToFindSectionNodeException
	{
		LayerNode layer = new LayerNode();
		FillSectionNode fill = new FillSectionNode();
		ExtrusionNode e = new ExtrusionNode();
		fill.addChildAtEnd(e);
		layer.addChildAtEnd(fill);

		NozzleTaskAssignment taskAssignment = new NozzleTaskAssignment(proxies(), settings(1, 0, 0, 0));

		assertThat(taskAssignment.chooseNozzleProxyByTask(e).getNozzleReferenceNumber()).isEqualTo(1);
	}

	@Test
	void chooseNozzleProxyByTask_noSectionAncestor_throws()
	{
		LayerNode layer = new LayerNode();
		ExtrusionNode e = new ExtrusionNode();
		layer.addChildAtEnd(e);

		NozzleTaskAssignment taskAssignment = new NozzleTaskAssignment(proxies(), settings(0, 0, 0, 0));

		assertThatThrownBy(() -> taskAssignment.chooseNozzleProxyByTask(e))
				.isInstanceOf(UnableToFindSectionNodeException.class);
	}
}
