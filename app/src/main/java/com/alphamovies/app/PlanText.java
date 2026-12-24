package com.alphamovies.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlanText {
    static final String[] IDS = {"monthly", "two-months", "six-months", "yearly"};
    private static final String[] PERIODS = {"P1M", "P2M", "P6M", "P1Y"};
    private static final String[] NAMES = {"Monthly", "Two months", "Six months", "Yearly"};
    private static final Pattern PERIOD = Pattern.compile("^P([1-9][0-9]{0,2})([DWMY])$");

    static String label(String id, String period) {
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id) && PERIODS[i].equals(period)) return NAMES[i];
        }
        return null;
    }

    static String describe(String period, int cycles, String price, boolean recurring) {
        Matcher m = PERIOD.matcher(period);
        if (!m.matches() || price == null || price.isEmpty()) return null;
        int n = Integer.parseInt(m.group(1));
        String unit = new String[]{"day", "week", "month", "year"}["DWMY".indexOf(m.group(2))];
        String rate = price + " every " + (n == 1 ? unit : n + " " + unit + "s");
        if (recurring) return rate;
        if (cycles < 0) return null;
        if (cycles > 1) return rate + " for " + cycles + " payments";
        return price + " for " + n + " " + unit + (n > 1 ? "s" : "");
    }

    private PlanText() {}
}
