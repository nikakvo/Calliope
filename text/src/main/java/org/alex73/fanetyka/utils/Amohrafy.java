// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.utils;

import java.util.HashMap;
import java.util.Map;

public class Amohrafy {
    private static final Map<String, String> naciski = new HashMap<>();
    static {
        ReadResource.readLines("amohrafy_naciski.txt").forEach(s -> naciski.put(s.replace("+", "").toLowerCase(), s.replace('+', StressUtils.STRESS_CHAR)));
    }

    public static String resolveAmohraf(String word) {
        return naciski.get(word.toLowerCase());
    }
}
