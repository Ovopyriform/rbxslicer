package org.rbxslicer.browser;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The page's chrome tokens, for the parts of the window the shell paints itself (the Windows/Linux
 * title bar strip and its menus). The page resolves the theme, so this follows the app setting and
 * the OS alike.
 *
 * @param fontStack the page's UI font stack (a CSS {@code font-family} list), or {@code ""}
 */
public record ChromePalette(Color surface3, Color surface4, Color text, Color text2, Color brand,
	Color surface2, Color border, Color text3, String fontStack)
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	/** The colour keys, in record order; all are required. */
	private static final String[] KEYS = {"surface3", "surface4", "text", "text2", "brand", "surface2",
		"border", "text3"};

	/** Names in a CSS font stack that are keywords, not installed families. */
	private static final Set<String> CSS_KEYWORDS = Set.of("-apple-system", "blinkmacsystemfont",
		"system-ui", "ui-sans-serif", "ui-monospace", "sans-serif", "serif", "monospace");

	/** @return whether the chrome is dark, judged by its background */
	public boolean dark()
	{
		return surface3.getRed() + surface3.getGreen() + surface3.getBlue() < 384;
	}

	/**
	 * A palette guessed from one background colour, for the first frames of a first run, before the
	 * page has reported its own.
	 */
	public static ChromePalette guess(Color background)
	{
		boolean dark = background.getRed() + background.getGreen() + background.getBlue() < 384;
		return new ChromePalette(background,
			dark ? background.brighter() : background.darker(),
			dark ? Color.WHITE : Color.BLACK,
			dark ? Color.LIGHT_GRAY : Color.DARK_GRAY,
			new Color(dark ? 0xE66A40 : 0xD85A30),
			dark ? background.darker() : background.brighter(),
			dark ? new Color(0x4A4A47) : new Color(0xD4D2CA),
			Color.GRAY,
			"");
	}

	/**
	 * @param node {@code {surface3, surface4, text, text2, brand, surface2, border, text3, font?}}
	 * @return the palette, or {@code null} when it is absent or any colour is not {@code #RRGGBB}
	 */
	public static ChromePalette parse(JsonNode node)
	{
		Color[] c = new Color[KEYS.length];
		for (int i = 0; i < KEYS.length; i++)
		{
			String value = node.path(KEYS[i]).asText("");
			if (!value.matches("#[0-9a-fA-F]{6}"))
				return null;
			c[i] = Color.decode(value);
		}
		return new ChromePalette(c[0], c[1], c[2], c[3], c[4], c[5], c[6], c[7], node.path("font").asText(""));
	}

	/** @return the palette as JSON, in the shape {@link #parse} reads */
	public String toJson()
	{
		Color[] c = {surface3, surface4, text, text2, brand, surface2, border, text3};
		var node = MAPPER.createObjectNode();
		for (int i = 0; i < KEYS.length; i++)
			node.put(KEYS[i], String.format("#%06X", c[i].getRGB() & 0xFFFFFF));
		node.put("font", fontStack);
		return node.toString();
	}

	/**
	 * @param json what {@link #toJson} wrote; may be {@code null}
	 * @return the palette, or {@code null} when {@code json} is absent or not a palette
	 */
	public static ChromePalette fromJson(String json)
	{
		if (json == null)
			return null;
		try
		{
			return parse(MAPPER.readTree(json));
		}
		catch (com.fasterxml.jackson.core.JsonProcessingException e)
		{
			return null;
		}
	}

	/**
	 * @return the first family of the page's font stack that is installed here, else the platform's
	 *         dialog font
	 */
	public Font font(float size)
	{
		Set<String> installed = Installed.FAMILIES;
		String family = Arrays.stream(fontStack.split(","))
			.map(name -> name.trim().replaceAll("^[\"']|[\"']$", ""))
			.filter(name -> !name.isEmpty() && !CSS_KEYWORDS.contains(name.toLowerCase()))
			.filter(installed::contains)
			.findFirst()
			.orElse(Font.DIALOG);
		return new Font(family, Font.PLAIN, 1).deriveFont(size);
	}

	/** The installed families, read once: the lookup is slow. */
	private static final class Installed
	{
		static final Set<String> FAMILIES = Arrays.stream(
			GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
			.collect(Collectors.toUnmodifiableSet());
	}
}
