// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

public class WordContext {
    public String word;
    /** One of the words of the base has a lemma that ends in "-ка". */
    public boolean ka;
    /** The word keeps its first "і" ("^і" in the base). */
    public boolean keepsI;
}
