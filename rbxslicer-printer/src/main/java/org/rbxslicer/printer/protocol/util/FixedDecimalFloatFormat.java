package org.rbxslicer.printer.protocol.util;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.FieldPosition;
import java.text.ParseException;
import java.util.Locale;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Formatter for Robox on-wire float fields.
 *
 * <p>Output is 8 characters maximum; largest value is 99999999, minimum 0.000001.
 * Leading spaces pad shorter values. Negative numbers also use leading spaces.
 *
 * <p>DecimalFormat is NOT thread-safe — instantiate one per thread.
 *
 * <p>Adapted from {@code celtech.roboxbase.comms.remote.FixedDecimalFloatFormat}.
 */
public class FixedDecimalFloatFormat extends DecimalFormat
{
	private static final long serialVersionUID = -6151549888729347749L;

	private static final Logger LOGGER = LogManager.getLogger();

	private final int fieldLength = 8;
	private String decimalSeparator = "";

	public FixedDecimalFloatFormat()
	{
		super("#.######", new DecimalFormatSymbols(Locale.UK));
		this.setGroupingUsed(false);
		this.decimalSeparator = decimalSeparator + this.getDecimalFormatSymbols().getDecimalSeparator();
	}

	private StringBuffer padResult(StringBuffer output)
	{
		if (output.length() > fieldLength && (output.indexOf(decimalSeparator) == -1 || output.indexOf(decimalSeparator) > fieldLength - 1))
			throw new NumberFormatException("Number length exceeds maximum (" + fieldLength + ") : " + output);

		int charactersToPad = fieldLength - output.length();

		if (charactersToPad < 0)
		{
			String originalNumber = output.toString();
			output.delete(fieldLength, output.length());
			LOGGER.warn("Truncated float from " + originalNumber + " to " + output);
		}

		while (charactersToPad > 0)
		{
			output.insert(0, " ");
			charactersToPad--;
		}

		return output;
	}

	@Override
	public StringBuffer format(double d, StringBuffer sb, FieldPosition fp)
	{
		StringBuffer formattedString = super.format(d, sb, fp);
		return padResult(formattedString);
	}

	@Override
	public StringBuffer format(long l, StringBuffer sb, FieldPosition fp)
	{
		StringBuffer formattedString = super.format(l, sb, fp);
		return padResult(formattedString);
	}

	@Override
	public Number parse(String string) throws ParseException
	{
		String stringToParse = string.trim();

		if (stringToParse.length() > fieldLength)
			throw new NumberFormatException("Number length exceeds maximum (" + fieldLength + ") : " + stringToParse);

		return super.parse(stringToParse);
	}
}
