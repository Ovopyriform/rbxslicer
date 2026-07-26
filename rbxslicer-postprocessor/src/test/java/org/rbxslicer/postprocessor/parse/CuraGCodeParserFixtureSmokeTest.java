package org.rbxslicer.postprocessor.parse;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.settings.PrinterInfo;

/**
 * Splits a real legacy fixture into layer buffers exactly as
 * {@code PostProcessor.java:287-335} does, and confirms every layer parses without throwing.
 * A fast, high-signal integration check before the full translated 29-test corpus lands — real
 * fixtures surface tokenizer/grammar gaps that small hand-written snippets don't.
 */
class CuraGCodeParserFixtureSmokeTest
{
	private static final PrinterInfo GENEROUS_BOUNDS = new PrinterInfo(500, 500, 500, true, true);

	private final CuraGCodeParser parser = new CuraGCodeParser();

	@Test
	void complexTestGcodeParsesEveryLayer() throws IOException
	{
		parseWholeFixture("complexTest.gcode");
	}

	@Test
	void curaTwoObjectsGcodeParsesEveryLayer() throws IOException
	{
		parseWholeFixture("curaTwoObjects.gcode");
	}

	@Test
	void cura2ColourDiceGcodeParsesEveryLayer() throws IOException
	{
		parseWholeFixture("cura_2_colour_dice.gcode");
	}

	private void parseWholeFixture(String fixtureName) throws IOException
	{
		List<String> layerBuffers = splitIntoLayerBuffers(fixtureName);
		assertThat(layerBuffers).isNotEmpty();

		LayerParseState state = LayerParseState.initial();
		int layerCount = 0;
		for (String buffer : layerBuffers)
		{
			LayerParseResult result = parser.parseLayer(buffer, state, GENEROUS_BOUNDS);
			state = result.stateOut();
			layerCount++;
		}

		assertThat(layerCount).isEqualTo(layerBuffers.size());
	}

	/** Mirrors PostProcessor.java:287-335's outer split loop: trim, drop blanks, split on ;LAYER:. */
	private static List<String> splitIntoLayerBuffers(String fixtureName) throws IOException
	{
		List<String> layerBuffers = new ArrayList<>();
		StringBuilder currentLayer = new StringBuilder();
		boolean inLayer = false;

		try (InputStream in = CuraGCodeParserFixtureSmokeTest.class
				.getResourceAsStream("/golden/input/" + fixtureName))
		{
			assertThat(in).as("fixture resource /golden/input/" + fixtureName).isNotNull();
			String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
			for (String rawLine : content.split("\n", -1))
			{
				String line = rawLine.strip();
				if (line.matches(";LAYER:-?\\d+"))
				{
					if (inLayer)
					{
						layerBuffers.add(currentLayer.toString());
					}
					currentLayer = new StringBuilder();
					inLayer = true;
				}
				if (inLayer && !line.isEmpty())
				{
					currentLayer.append(line).append('\n');
				}
			}
			if (inLayer)
			{
				layerBuffers.add(currentLayer.toString());
			}
		}
		return layerBuffers;
	}
}
