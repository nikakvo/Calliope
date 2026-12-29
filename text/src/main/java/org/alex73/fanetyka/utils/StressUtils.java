// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.utils;

/** From the reader of GrammarDB (org.alex73.grammardb.StressUtils), only what the rules use. */
public class StressUtils {
    public static final char STRESS_CHAR = '\u0301';
    public static final char APOSTRAF = '\u02BC';
    public static final String STRESS_CHARS = "+\u0301\u00b4";

    public static final String HALOSNYJA = "ёуеыаоэяіюЁУЕЫАОЭЯІЮ";
    public static final String USUALLY_STRESSED = "ёоЁО";

    public static String unstress(String stressedWord) {
        if (!hasStress(stressedWord)) {
            return stressedWord;
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < stressedWord.length(); i++) {
            char c = stressedWord.charAt(i);
            if (STRESS_CHARS.indexOf(c) < 0) {
                s.append(c);
            }
        }
        return s.toString();
    }

    public static boolean hasStress(String word) {
        for (int i = 0; i < word.length(); i++) {
            if (STRESS_CHARS.indexOf(word.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Find stress syll by ё, о using possible value. If possible < 0 - find first.
     */
    public static int getUsuallyStressedSyll(String word, int possible) {
        int r = 0;
        if (possible >= 0) {
            for (int i = 0; i < word.length(); i++) {
                char c = word.charAt(i);
                if (possible == r && USUALLY_STRESSED.indexOf(c) >= 0) {
                    return r;
                }
                if (HALOSNYJA.indexOf(c) >= 0) {
                    r++;
                }
            }
        }
        int count = 0;
        int result = -1;
        r = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (USUALLY_STRESSED.indexOf(c) >= 0) {
                result = r;
                count++;
            }
            if (HALOSNYJA.indexOf(c) >= 0) {
                r++;
            }
            if (c == '-') {
                return -1;
            }
        }
        return count == 1 ? result : -1;
    }

    public static String setUsuallyStress(String word) {
        if (hasStress(word)) {
            return word;
        }
        if (syllCount(word) == 1) {
            return setStressFromStart(word, 0);
        }
        int u = getUsuallyStressedSyll(word, -1);
        if (u >= 0) {
            return setStressFromStart(word, u);
        }
        return word;
    }

    /**
     * Returns array of boolean values, where each value indicates whether the
     * corresponding syll in the word is stressed.
     */
    public static boolean[] getStressMap(String word) {
        boolean[] result = new boolean[syllCount(word)];
        int r = 0;
        for (int i = 0; i < word.length() - 1; i++) {
            char c = word.charAt(i);
            boolean halosnaja = HALOSNYJA.indexOf(c) >= 0;
            if (halosnaja) {
                char c1 = word.charAt(i + 1);
                if (STRESS_CHARS.indexOf(c1) >= 0) {
                    result[r] = true;
                }
                r++;
            }
        }
        return result;
    }

    /**
     * Applies stress map to the word, returning a new word with stress characters
     * inserted.
     */
    public static String applyStressMap(String word, boolean[] stressMap) {
        StringBuilder result = new StringBuilder();
        int r = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            result.append(c);
            boolean halosnaja = HALOSNYJA.indexOf(c) >= 0;
            if (halosnaja) {
                if (stressMap[r]) {
                    result.append(STRESS_CHAR);
                }
                r++;
            }
        }
        return result.toString();
    }

    public static String setStressFromStart(String word, int pos) {
        if (pos < 0) {
            return word;
        }
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            boolean halosnaja = HALOSNYJA.indexOf(c) >= 0;
            if (halosnaja) {
                if (pos == 0) {
                    return word.substring(0, i + 1) + STRESS_CHAR + word.substring(i + 1);
                } else {
                    pos--;
                }
            }
        }
        return word;
    }

    public static int syllCount(String word) {
        int r = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            boolean halosnaja = HALOSNYJA.indexOf(c) >= 0;
            if (halosnaja) {
                r++;
            }
        }
        return r;
    }
}
