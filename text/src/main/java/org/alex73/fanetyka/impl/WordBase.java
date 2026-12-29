// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

import java.util.List;

/**
 * The word forms of GrammarDB, in the place of its GrammarFinder.
 */
public interface WordBase {
    class Word {
        /** The form with stress (U+0301) and the borders "/" and "|", its own changes of sounds applied. */
        public final String form;
        /** The form as it is written, with stress. */
        public final String written;
        public final boolean bordersKnown, ka, keepsI, capital;

        public Word(String form, String written, boolean bordersKnown, boolean ka, boolean keepsI, boolean capital) {
            this.form = form;
            this.written = written;
            this.bordersKnown = bordersKnown;
            this.ka = ka;
            this.keepsI = keepsI;
            this.capital = capital;
        }
    }

    /** All forms written like [word] (small letters, no stress, "г" for "ґ"), the best one first. */
    List<Word> find(String word);

    /** The pronunciation in IPA of a word that has its own one, else null. */
    String pronunciation(String word);
}
