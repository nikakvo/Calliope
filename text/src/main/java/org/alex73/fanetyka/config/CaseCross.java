// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.config;

import java.util.HashMap;
import java.util.Map;

import org.alex73.fanetyka.impl.Huk;

public class CaseCross {

    public Map<Huk.BAZAVY_HUK, Map<Huk.BAZAVY_HUK, TypZmiahcennia>> values = new HashMap<>();

    public String[][] table;

    public static class TypZmiahcennia {
        public boolean nievyznacana;
        public boolean zmiahcajecca;
        public boolean pierakrocvajeMiezyUsizredzinieSlova;
        public boolean pierakrocvajeMiezySlou;
    }
}
