package org.rbxslicer.postprocessor.parse;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.rbxslicer.postprocessor.node.CommentNode;
import org.rbxslicer.postprocessor.node.ExtrusionNode;
import org.rbxslicer.postprocessor.node.FillSectionNode;
import org.rbxslicer.postprocessor.node.GCodeDirectiveNode;
import org.rbxslicer.postprocessor.node.GCodeEventNode;
import org.rbxslicer.postprocessor.node.InnerPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.LayerChangeDirectiveNode;
import org.rbxslicer.postprocessor.node.LayerNode;
import org.rbxslicer.postprocessor.node.MCodeNode;
import org.rbxslicer.postprocessor.node.ObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OrphanObjectDelineationNode;
import org.rbxslicer.postprocessor.node.OrphanSectionNode;
import org.rbxslicer.postprocessor.node.OuterPerimeterSectionNode;
import org.rbxslicer.postprocessor.node.RetractNode;
import org.rbxslicer.postprocessor.node.SectionNode;
import org.rbxslicer.postprocessor.node.SkinSectionNode;
import org.rbxslicer.postprocessor.node.SkirtSectionNode;
import org.rbxslicer.postprocessor.node.SupportInterfaceSectionNode;
import org.rbxslicer.postprocessor.node.SupportSectionNode;
import org.rbxslicer.postprocessor.node.TravelNode;
import org.rbxslicer.postprocessor.node.UnrecognisedLineNode;
import org.rbxslicer.postprocessor.node.UnretractNode;
import org.rbxslicer.postprocessor.settings.PrinterInfo;

/**
 * Hand-written recursive-descent replacement for the legacy parboiled grammar
 * (`Cura4PlusGCodeParser` + its `GCodeParser` base — see {@code GCODE_POSTPROCESSING.md} §4 and
 * §17 decision 1). Operates one already-split layer buffer at a time, matching the legacy
 * per-layer parboiled invocation (`PostProcessor.java:577-602`).
 *
 * <p><b>Preconditions on the input buffer</b> (asserted, not merely assumed — see
 * {@code PostProcessor.java:287-335} for where legacy establishes them before ever reaching the
 * grammar): every line trimmed (no leading/trailing whitespace, no {@code \r}), blank lines
 * dropped, the buffer ends with a trailing {@code \n}, and the buffer starts with exactly one
 * {@code ;LAYER:<int>} line. No blank-line rule and no EOI handling are needed as a result.
 *
 * <p><b>Structural note, not obvious from reading the grammar in isolation:</b> a
 * {@link org.rbxslicer.postprocessor.node.LayerNode}'s direct children are always
 * {@code ObjectDelineationNode} or {@code OrphanObjectDelineationNode} — content with no
 * preceding {@code T<n>} line is never a bare child of the layer. This falls out of
 * {@code OrphanObjectSection}'s {@code FirstOf(TravelDirective, AnySection)} loop, where
 * {@code AnySection}'s {@code OrphanSection} fallback greedily absorbs every
 * {@code ChildDirective}-shaped line up to the next real boundary (a {@code T<n>} line or a
 * section designator) via its own inner loop — so a plain top-level comment or M-code line ends
 * up wrapped two levels deep: {@code OrphanObjectDelineationNode > OrphanSectionNode >
 * <the actual node>}. Verified against a hand-traced grammar derivation and pinned by
 * {@code CuraGCodeParserSmokeTest}.
 *
 * <p>Only <code>;TYPE:SKIRT</code> handling differs from the legacy grammar on purpose — ledger
 * row P-05 fixes the legacy asymmetry where {@code NotASection()}/{@code CommentDirective()}
 * omitted the skirt designator while {@code IsASection()} included it, letting a skirt marker be
 * swallowed as a plain comment. Every designator is treated symmetrically here.
 */
public final class CuraGCodeParser
{
	private static final Pattern LAYER_LINE = Pattern.compile("^;LAYER:(-?\\d+)$");
	private static final Pattern OBJECT_LINE = Pattern.compile("^T(\\d+)(?:\\s*;(.*))?$");
	private static final Pattern MCODE_LINE =
			Pattern.compile("^M(\\d{1,3})(?: S(\\d*))?(?: T(\\d*))?(?:\\s*;(.*))?$");
	private static final Pattern BARE_GCODE_LINE = Pattern.compile("^G(\\d{1,2})$");
	// Any line containing a capital T anywhere fails legacy's UnrecognisedLine() rule
	// (NoneOf("T\n")) — ledger row P-02. We replicate that as a hard failure rather than silently
	// stripping the T, so the diagnostic points at the real cause.
	private static final Pattern CONTAINS_T = Pattern.compile("T");

	private static final String[] SECTION_DESIGNATORS = {
			FillSectionNode.designator, SkinSectionNode.designator, SkirtSectionNode.designator,
			SupportInterfaceSectionNode.designator, SupportSectionNode.designator,
			OuterPerimeterSectionNode.designator, InnerPerimeterSectionNode.designator,
	};

	/**
	 * Parses one layer buffer.
	 *
	 * @param layerBuffer the buffer for exactly one layer — see the class-level preconditions.
	 * @param stateIn carry-over state from the previous layer (or {@link LayerParseState#initial()}).
	 * @param printerInfo print-volume bounds for X/Y/Z validation.
	 * @return the parsed layer plus carry-over state for the next call.
	 * @throws GCodeParseException if the buffer cannot be parsed, or a coordinate falls outside
	 * {@code printerInfo}'s print volume.
	 */
	public LayerParseResult parseLayer(String layerBuffer, LayerParseState stateIn, PrinterInfo printerInfo)
	{
		List<String> lines = new ArrayList<>();
		for (String line : layerBuffer.split("\n", -1))
		{
			if (line.isEmpty())
			{
				continue;
			}
			splitZMoveWithRetraction(line, lines);
		}

		Cursor cursor = new Cursor(lines, stateIn, printerInfo);

		if (lines.isEmpty())
		{
			throw new GCodeParseException(stateIn.currentObject(), 0, "", "empty layer buffer");
		}

		Matcher layerMatch = LAYER_LINE.matcher(lines.get(0));
		if (!layerMatch.matches())
		{
			throw new GCodeParseException(-1, 0, lines.get(0), "expected ;LAYER:<n> as the first line");
		}
		int layerNumber = Integer.parseInt(layerMatch.group(1));
		cursor.layerNumber = layerNumber;
		cursor.advance(); // consume the ;LAYER: line

		LayerNode layerNode = new LayerNode(layerNumber);
		layerNode.setGCodeLineNumber(++cursor.currentLineNumber);

		while (cursor.hasNext())
		{
			GCodeEventNode child = parseTopLevelConstruct(cursor);
			layerNode.addChildAtEnd(child);
		}

		layerNode.setLayerHeight_mm(cursor.currentLayerHeight);

		LayerParseState stateOut = new LayerParseState(
				cursor.currentLineNumber, cursor.feedrateInForce, cursor.currentObject, cursor.currentSection,
				cursor.currentXPosition, cursor.currentYPosition, cursor.currentHeadHeight);
		return new LayerParseResult(layerNode, stateOut);
	}

	// ---- Top-level dispatch: ObjectSection | OrphanObjectSection | ChildDirective ----

	private GCodeEventNode parseTopLevelConstruct(Cursor cursor)
	{
		Matcher objectMatch = OBJECT_LINE.matcher(cursor.peek());
		if (objectMatch.matches())
		{
			return parseObjectSection(cursor, objectMatch);
		}

		GCodeEventNode orphanObject = tryParseOrphanObjectSection(cursor);
		if (orphanObject != null)
		{
			return orphanObject;
		}

		return parseChildDirective(cursor);
	}

	// ---- ObjectSection: T<n>[;comment] [travel] AnySection+ ----

	private GCodeEventNode parseObjectSection(Cursor cursor, Matcher objectMatch)
	{
		int objectNumber = Integer.parseInt(objectMatch.group(1));
		cursor.advance();

		ObjectDelineationNode node = new ObjectDelineationNode();

		GCodeEventNode travel = tryParseTravelDirective(cursor);
		if (travel != null)
		{
			node.addChildAtEnd(travel);
		}

		int sectionsAdded = 0;
		while (cursor.hasNext())
		{
			GCodeEventNode section = tryParseAnySection(cursor);
			if (section == null)
			{
				break;
			}
			node.addChildAtEnd(section);
			sectionsAdded++;
		}
		if (sectionsAdded == 0)
		{
			// Ledger P-01: legacy's ObjectSection() requires OneOrMore(AnySection()) — a bare
			// T<n> with nothing recognisable after it fails the whole layer.
			throw cursor.error("object " + objectNumber + " has no recognisable section following it");
		}

		node.setObjectNumber(objectNumber);
		cursor.currentObject = objectNumber;
		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	// ---- OrphanObjectSection: (travel | AnySection)+, no leading T ----

	private GCodeEventNode tryParseOrphanObjectSection(Cursor cursor)
	{
		List<GCodeEventNode> children = new ArrayList<>();
		while (cursor.hasNext())
		{
			GCodeEventNode next = tryParseTravelDirective(cursor);
			if (next == null)
			{
				next = tryParseAnySection(cursor);
			}
			if (next == null)
			{
				break;
			}
			children.add(next);
		}

		if (children.isEmpty())
		{
			return null;
		}

		OrphanObjectDelineationNode node = new OrphanObjectDelineationNode();
		for (GCodeEventNode child : children)
		{
			node.addChildAtEnd(child);
		}
		node.setPotentialObjectNumber(cursor.currentObject);
		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	// ---- AnySection: one of the 7 designators, or OrphanSection as fallback ----

	private GCodeEventNode tryParseAnySection(Cursor cursor)
	{
		if (!cursor.hasNext())
		{
			return null;
		}
		String designator = matchSectionDesignator(cursor.peek());
		SectionNode node;
		if (designator != null)
		{
			cursor.advance();
			node = newSectionNode(designator);
		}
		else if (isSectionBoundary(cursor.peek()) || isObjectLine(cursor.peek()))
		{
			// A designator line that failed the exact-match above (pathological trailing
			// content) or a T<n> line — not this section's to consume.
			return null;
		}
		else
		{
			node = tryStartOrphanSection(cursor);
			if (node == null)
			{
				return null;
			}
		}

		List<GCodeEventNode> children = new ArrayList<>();
		while (cursor.hasNext() && !isSectionBoundary(cursor.peek()) && !isObjectLine(cursor.peek()))
		{
			children.add(parseChildDirective(cursor));
		}
		for (GCodeEventNode child : children)
		{
			node.addChildAtEnd(child);
		}
		node.setGCodeLineNumber(++cursor.currentLineNumber);
		if (designator != null)
		{
			cursor.currentSection = designator;
		}
		return node;
	}

	/**
	 * OrphanSection only starts if there is at least one consumable {@code ChildDirective} line
	 * ahead — legacy's {@code NotASection()} guard plus {@code OneOrMore(ChildDirective())}.
	 */
	private SectionNode tryStartOrphanSection(Cursor cursor)
	{
		if (!cursor.hasNext() || isSectionBoundary(cursor.peek()) || isObjectLine(cursor.peek()))
		{
			return null;
		}
		return newOrphanOrCarriedSectionNode(cursor.currentSection);
	}

	private SectionNode newOrphanOrCarriedSectionNode(String currentSection)
	{
		if (currentSection != null)
		{
			SectionNode carried = newSectionNode(currentSection);
			if (carried != null)
			{
				return carried;
			}
		}
		return new OrphanSectionNode();
	}

	private SectionNode newSectionNode(String designator)
	{
		if (designator.equals(FillSectionNode.designator)) return new FillSectionNode();
		if (designator.equals(SkinSectionNode.designator)) return new SkinSectionNode();
		if (designator.equals(SkirtSectionNode.designator)) return new SkirtSectionNode();
		if (designator.equals(SupportInterfaceSectionNode.designator)) return new SupportInterfaceSectionNode();
		if (designator.equals(SupportSectionNode.designator)) return new SupportSectionNode();
		if (designator.equals(OuterPerimeterSectionNode.designator)) return new OuterPerimeterSectionNode();
		if (designator.equals(InnerPerimeterSectionNode.designator)) return new InnerPerimeterSectionNode();
		return null;
	}

	private String matchSectionDesignator(String line)
	{
		for (String designator : SECTION_DESIGNATORS)
		{
			if (line.equals(designator))
			{
				return designator;
			}
		}
		return null;
	}

	/** True if the line looks like a section designator at all (even a malformed one) — a boundary either way. */
	private boolean isSectionBoundary(String line)
	{
		for (String designator : SECTION_DESIGNATORS)
		{
			if (line.startsWith(designator))
			{
				return true;
			}
		}
		return false;
	}

	private boolean isObjectLine(String line)
	{
		return OBJECT_LINE.matcher(line).matches();
	}

	// ---- ChildDirective: Comment | MCode | LayerChange | GCodeDirective | Retract | Unretract | Travel | Extrusion | Unrecognised ----

	private GCodeEventNode parseChildDirective(Cursor cursor)
	{
		String line = cursor.peek();

		if (line.startsWith(";"))
		{
			if (isSectionBoundary(line))
			{
				throw cursor.error("section designator encountered where a plain comment or content line was expected");
			}
			cursor.advance();
			CommentNode node = new CommentNode(line.substring(1));
			node.setGCodeLineNumber(++cursor.currentLineNumber);
			return node;
		}

		Matcher mcode = MCODE_LINE.matcher(line);
		if (mcode.matches())
		{
			cursor.advance();
			return buildMCodeNode(mcode, cursor);
		}

		GCodeEventNode layerChange = tryParseLayerChangeDirective(cursor);
		if (layerChange != null)
		{
			return layerChange;
		}

		Matcher bareG = BARE_GCODE_LINE.matcher(line);
		if (bareG.matches())
		{
			cursor.advance();
			GCodeDirectiveNode node = new GCodeDirectiveNode();
			node.setGValue(Integer.parseInt(bareG.group(1)));
			node.setGCodeLineNumber(++cursor.currentLineNumber);
			return node;
		}

		GCodeEventNode retract = tryParseRetractDirective(cursor);
		if (retract != null)
		{
			return retract;
		}

		GCodeEventNode unretract = tryParseUnretractDirective(cursor);
		if (unretract != null)
		{
			return unretract;
		}

		GCodeEventNode travel = tryParseTravelDirective(cursor);
		if (travel != null)
		{
			return travel;
		}

		GCodeEventNode extrusion = tryParseExtrusionDirective(cursor);
		if (extrusion != null)
		{
			return extrusion;
		}

		return parseUnrecognisedLine(cursor);
	}

	private MCodeNode buildMCodeNode(Matcher mcode, Cursor cursor)
	{
		MCodeNode node = new MCodeNode();
		node.setMNumber(Integer.parseInt(mcode.group(1)));

		String sValue = mcode.group(2);
		if (sValue != null)
		{
			if (sValue.isEmpty())
			{
				node.setSOnly(true);
			}
			else
			{
				node.setSNumber(Integer.parseInt(sValue));
			}
		}

		String tValue = mcode.group(3);
		if (tValue != null)
		{
			if (tValue.isEmpty())
			{
				node.setTOnly(true);
			}
			else
			{
				node.setTNumber(Integer.parseInt(tValue));
			}
		}

		String comment = mcode.group(4);
		if (comment != null)
		{
			node.setCommentText(comment);
		}

		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	// ---- G0/G1 movement line tokenizer, shared by LayerChange/Retract/Unretract/Travel/Extrusion ----

	private static final Pattern TOKEN = Pattern.compile("([A-Za-z])(-?[+]?\\d+(?:\\.\\d+)?|[+-]?\\d+(?:\\.\\d+)?)");

	/** A tokenized G0/G1 line: the letter following "G0 "/"G1 " and its per-letter values, plus trailing comment. */
	private record GLine(char command, java.util.Map<Character, String> tokens, List<Character> order, String comment) {}

	private GLine tokenizeGLine(String line)
	{
		if (!line.startsWith("G0 ") && !line.startsWith("G1 "))
		{
			return null;
		}
		char command = line.charAt(1);
		String rest = line.substring(3);

		String comment = null;
		int semi = rest.indexOf(';');
		if (semi >= 0)
		{
			comment = rest.substring(semi + 1);
			rest = rest.substring(0, semi).stripTrailing();
		}

		java.util.LinkedHashMap<Character, String> tokens = new java.util.LinkedHashMap<>();
		List<Character> order = new ArrayList<>();
		for (String part : rest.split(" +"))
		{
			if (part.isEmpty())
			{
				continue;
			}
			Matcher m = TOKEN.matcher(part);
			if (!m.matches())
			{
				return null;
			}
			char letter = Character.toUpperCase(m.group(1).charAt(0));
			tokens.put(letter, m.group(2));
			order.add(letter);
		}
		return new GLine(command, tokens, order, comment);
	}

	/**
	 * Adds {@code line} to {@code lines}, splitting a Z-only move that carries an extruder word
	 * ({@code G1 F5400 Z20.1 E32.47131}) into the retract/unretract and the move. CuraEngine 5
	 * folds the extruder-switch prime into the hop-down this way when a layer opens on a tool
	 * change; everywhere else it writes the same two things as separate lines. Left whole, the line
	 * fails the retract/unretract and travel shapes (both reject {@code Z}) and parses as a real
	 * extrusion, so the prime is printed as material on the valve-open plunge.
	 *
	 * <p>The retract/unretract goes first, matching the separate-line order, so the node sequence
	 * downstream is the one a normal tool switch produces. An extruding move always has X/Y, so a
	 * Z-only move with E/D is never a real extrusion.
	 */
	private void splitZMoveWithRetraction(String line, List<String> lines)
	{
		GLine gLine = tokenizeGLine(line);
		boolean zOnlyWithExtruder = gLine != null
				&& gLine.tokens().containsKey('Z')
				&& !gLine.tokens().containsKey('X') && !gLine.tokens().containsKey('Y')
				&& (gLine.tokens().containsKey('E') || gLine.tokens().containsKey('D'));
		if (!zOnlyWithExtruder)
		{
			lines.add(line);
			return;
		}

		StringBuilder retraction = new StringBuilder("G1");
		String f = gLine.tokens().get('F');
		if (f != null)
		{
			retraction.append(" F").append(f);
		}
		for (char letter : new char[] { 'E', 'D' })
		{
			String value = gLine.tokens().get(letter);
			if (value != null)
			{
				retraction.append(' ').append(letter).append(value);
			}
		}
		lines.add(retraction.toString());

		// The move inherits the feedrate in force, which the line above just set.
		StringBuilder move = new StringBuilder().append('G').append(gLine.command()).append(" Z").append(gLine.tokens().get('Z'));
		if (gLine.comment() != null)
		{
			move.append(" ;").append(gLine.comment());
		}
		lines.add(move.toString());
	}

	private GCodeEventNode tryParseLayerChangeDirective(Cursor cursor)
	{
		if (!cursor.hasNext())
		{
			return null;
		}
		GLine gLine = tokenizeGLine(cursor.peek());
		if (gLine == null || !gLine.tokens().containsKey('Z')
				|| gLine.tokens().containsKey('D') || gLine.tokens().containsKey('E'))
		{
			return null;
		}

		cursor.advance();
		LayerChangeDirectiveNode node = new LayerChangeDirectiveNode();

		Double f = numeric(gLine, 'F');
		node.getFeedrate().setFeedRate_mmPerMin(f != null ? f : cursor.feedrateInForce);
		if (f != null)
		{
			cursor.feedrateInForce = f;
		}

		Double x = numeric(gLine, 'X');
		if (x != null)
		{
			cursor.validateX(x);
			node.getMovement().setX(x);
			cursor.currentXPosition = x;
		}
		else
		{
			node.getMovement().setX(cursor.currentXPosition);
		}

		Double y = numeric(gLine, 'Y');
		if (y != null)
		{
			cursor.validateY(y);
			node.getMovement().setY(y);
			cursor.currentYPosition = y;
		}
		else
		{
			node.getMovement().setY(cursor.currentYPosition);
		}

		double z = numeric(gLine, 'Z');
		cursor.validateZ(z);
		node.getMovement().setZ(z);
		cursor.currentHeadHeight = z;

		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	private GCodeEventNode tryParseRetractDirective(Cursor cursor)
	{
		return tryParseRetractOrUnretract(cursor, true);
	}

	private GCodeEventNode tryParseUnretractDirective(Cursor cursor)
	{
		return tryParseRetractOrUnretract(cursor, false);
	}

	private GCodeEventNode tryParseRetractOrUnretract(Cursor cursor, boolean retract)
	{
		if (!cursor.hasNext())
		{
			return null;
		}
		String line = cursor.peek();
		if (!line.startsWith("G1 "))
		{
			return null;
		}
		GLine gLine = tokenizeGLine(line);
		if (gLine == null)
		{
			return null;
		}
		if (gLine.tokens().containsKey('X') || gLine.tokens().containsKey('Y') || gLine.tokens().containsKey('Z'))
		{
			return null;
		}
		Double d = numeric(gLine, 'D');
		Double e = numeric(gLine, 'E');
		if (d == null && e == null)
		{
			return null;
		}
		if ((d != null && (retract ? d >= 0 : d < 0)) || (e != null && (retract ? e >= 0 : e < 0)))
		{
			return null;
		}

		cursor.advance();
		GCodeEventNode node = retract ? new RetractNode() : new UnretractNode();
		var extrusion = (retract ? ((RetractNode) node).getExtrusion() : ((UnretractNode) node).getExtrusion());
		var feedrate = (retract ? ((RetractNode) node).getFeedrate() : ((UnretractNode) node).getFeedrate());

		if (d != null) extrusion.setD(d);
		if (e != null) extrusion.setE(e);

		Double f = numeric(gLine, 'F');
		feedrate.setFeedRate_mmPerMin(f != null ? f : cursor.feedrateInForce);
		if (f != null)
		{
			cursor.feedrateInForce = f;
		}

		if (gLine.comment() != null)
		{
			node.setCommentText(gLine.comment());
		}

		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	private GCodeEventNode tryParseTravelDirective(Cursor cursor)
	{
		if (!cursor.hasNext())
		{
			return null;
		}
		GLine gLine = tokenizeGLine(cursor.peek());
		if (gLine == null)
		{
			return null;
		}
		if (gLine.tokens().containsKey('Z') || gLine.tokens().containsKey('D') || gLine.tokens().containsKey('E'))
		{
			return null;
		}
		if (!gLine.tokens().containsKey('X') && !gLine.tokens().containsKey('Y'))
		{
			return null;
		}

		cursor.advance();
		TravelNode node = new TravelNode();

		Double f = numeric(gLine, 'F');
		node.getFeedrate().setFeedRate_mmPerMin(f != null ? f : cursor.feedrateInForce);
		if (f != null)
		{
			cursor.feedrateInForce = f;
		}

		Double x = numeric(gLine, 'X');
		if (x != null)
		{
			cursor.validateX(x);
			node.getMovement().setX(x);
			cursor.currentXPosition = x;
		}
		else
		{
			node.getMovement().setX(cursor.currentXPosition);
		}

		Double y = numeric(gLine, 'Y');
		if (y != null)
		{
			cursor.validateY(y);
			node.getMovement().setY(y);
			cursor.currentYPosition = y;
		}
		else
		{
			node.getMovement().setY(cursor.currentYPosition);
		}

		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	private GCodeEventNode tryParseExtrusionDirective(Cursor cursor)
	{
		if (!cursor.hasNext())
		{
			return null;
		}
		String line = cursor.peek();
		if (!line.startsWith("G1 "))
		{
			return null;
		}
		GLine gLine = tokenizeGLine(line);
		if (gLine == null)
		{
			return null;
		}
		Double d = numeric(gLine, 'D');
		Double e = numeric(gLine, 'E');
		if (d == null && e == null)
		{
			return null;
		}
		if ((d != null && d < 0) || (e != null && e < 0))
		{
			return null;
		}

		cursor.advance();
		ExtrusionNode node = new ExtrusionNode();

		// Correction: an earlier pass claimed ExtrusionDirective has no else-branch inheriting
		// feedrateInForce, based on reading only the directive's own action code. That's wrong -
		// the actual inheritance lives one level down, in the shared Feedrate(Var) grammar rule
		// every directive calls: FirstOf(match "F<n>" and update feedrateInForce, OR an
		// unconditional fallback action that sets the var to the current feedrateInForce). That
		// second alternative always succeeds, so fValue.isSet() is unconditionally true after
		// calling it - every directive inherits when F is absent, Extrusion included, with zero
		// exceptions. Confirmed empirically against the real legacy parser (not just re-reading
		// the source): a 3-line scratch input with F only on the first line showed
		// isFeedrateSet()==true / F==480.0 on all three parsed ExtrusionNodes. Matches
		// Retract/Unretract/Travel/LayerChange's pattern exactly, just implemented differently.
		Double f = numeric(gLine, 'F');
		node.getFeedrate().setFeedRate_mmPerMin(f != null ? f : cursor.feedrateInForce);
		if (f != null)
		{
			cursor.feedrateInForce = f;
		}

		Double x = numeric(gLine, 'X');
		if (x != null)
		{
			cursor.validateX(x);
			node.getMovement().setX(x);
			cursor.currentXPosition = x;
		}
		else
		{
			node.getMovement().setX(cursor.currentXPosition);
		}

		Double y = numeric(gLine, 'Y');
		if (y != null)
		{
			cursor.validateY(y);
			node.getMovement().setY(y);
			cursor.currentYPosition = y;
		}
		else
		{
			node.getMovement().setY(cursor.currentYPosition);
		}

		Double z = numeric(gLine, 'Z');
		if (z != null)
		{
			cursor.validateZ(z);
			node.getMovement().setZ(z);
			cursor.currentHeadHeight = z;
		}

		if (d != null) node.getExtrusion().setD(d);
		if (e != null) node.getExtrusion().setE(e);

		if (gLine.comment() != null)
		{
			node.setCommentText(gLine.comment());
		}

		// Legacy: "make sure the layer height is based on where we are extruding."
		cursor.currentLayerHeight = cursor.currentHeadHeight;

		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	private GCodeEventNode parseUnrecognisedLine(Cursor cursor)
	{
		String line = cursor.peek();
		if (CONTAINS_T.matcher(line).find())
		{
			// Ledger P-02: legacy's UnrecognisedLine() uses NoneOf("T\n"), rejecting the whole
			// line if a capital T appears anywhere, not just at position 0.
			throw cursor.error("line contains 'T' and cannot be classified as any recognised directive");
		}
		cursor.advance();
		UnrecognisedLineNode node = new UnrecognisedLineNode(line);
		node.setGCodeLineNumber(++cursor.currentLineNumber);
		return node;
	}

	private static Double numeric(GLine gLine, char letter)
	{
		String v = gLine.tokens().get(letter);
		return v == null ? null : Double.valueOf(v);
	}

	// ---- Cursor: mutable per-call parse state ----

	private static final class Cursor
	{
		final List<String> lines;
		int pos = 0;
		int layerNumber;
		int currentLineNumber;
		double feedrateInForce;
		int currentObject;
		String currentSection;
		double currentXPosition = 0;
		double currentYPosition = 0;
		double currentHeadHeight = 0;
		double currentLayerHeight = 0;
		final PrinterInfo printerInfo;

		Cursor(List<String> lines, LayerParseState stateIn, PrinterInfo printerInfo)
		{
			this.lines = lines;
			this.currentLineNumber = stateIn.startingLineNumber();
			this.feedrateInForce = stateIn.feedrateInForce();
			this.currentObject = stateIn.currentObject();
			this.currentSection = stateIn.currentSection();
			this.currentXPosition = stateIn.currentX();
			this.currentYPosition = stateIn.currentY();
			this.currentHeadHeight = stateIn.currentZ();
			this.printerInfo = printerInfo;
		}

		boolean hasNext()
		{
			return pos < lines.size();
		}

		String peek()
		{
			return lines.get(pos);
		}

		void advance()
		{
			pos++;
		}

		GCodeParseException error(String reason)
		{
			return new GCodeParseException(layerNumber, pos, hasNext() ? peek() : "<end of layer>", reason);
		}

		void validateX(double value)
		{
			if (printerInfo.printVolumeWidthMm() > 0 && (value > printerInfo.printVolumeWidthMm() || value < 0))
			{
				throw error("X value outside bed: " + value);
			}
		}

		void validateY(double value)
		{
			if (printerInfo.printVolumeDepthMm() > 0 && (value > printerInfo.printVolumeDepthMm() || value < 0))
			{
				throw error("Y value outside bed: " + value);
			}
		}

		void validateZ(double value)
		{
			// +0.2mm tolerance: firmware v753+ supports a 100.2mm max Z — see ARR-26/ARR-21.
			if (printerInfo.printVolumeHeightMm() > 0
					&& (value > (printerInfo.printVolumeHeightMm() + 0.2) || value < 0))
			{
				throw error("Z value outside bed: " + value);
			}
		}
	}
}
