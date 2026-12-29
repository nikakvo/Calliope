// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl.str;

import java.util.Map;

import org.alex73.fanetyka.impl.Huk;

/**
 * Канвертавання гукаў у String для школьнай натацыі.
 * 
 * Combining Double Inverted Breve - U+0361
 */
public class ToStringSkolny extends ToStringBase {
    private static final Map<Huk.POUNY_HUK, String> SKOLNY_MAP = loadOutputMap("out_skolny.txt");

    @Override
    protected char getStressCharBefore() {
        return 0;
    }

    @Override
    protected char getStressCharAfter() {
        return '\u0301';
    }

    @Override
    protected char getPadvojenyChar() {
        return ':';
    }

    @Override
    public String huk2str(Huk huk) {
        return SKOLNY_MAP.get(huk.pouny());
    }
}
