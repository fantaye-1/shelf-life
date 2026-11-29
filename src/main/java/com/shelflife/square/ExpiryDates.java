package com.shelflife.square;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the date a store owner types into Square's "Expiration date" field. US style comes first
 * because that is how dates are printed on US packaging: {@code 12/31/2026}, {@code 12/31/26},
 * {@code 12-31-2026}; ISO {@code 2026-12-31} works too. Anything else is ignored, never guessed.
 */
final class ExpiryDates {

    private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
    private static final Pattern US = Pattern.compile("(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{2}|\\d{4})");

    private ExpiryDates() {
    }

    /** The date, or null when the text is blank or not a real date in a format above. */
    static LocalDate parse(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        try {
            Matcher iso = ISO.matcher(value);
            if (iso.matches()) {
                return LocalDate.of(Integer.parseInt(iso.group(1)), Integer.parseInt(iso.group(2)),
                        Integer.parseInt(iso.group(3)));
            }
            Matcher us = US.matcher(value);
            if (us.matches()) {
                int year = Integer.parseInt(us.group(3));
                if (us.group(3).length() == 2) {
                    year += 2000;
                }
                return LocalDate.of(year, Integer.parseInt(us.group(1)), Integer.parseInt(us.group(2)));
            }
        } catch (DateTimeException e) {
            return null;
        }
        return null;
    }
}
