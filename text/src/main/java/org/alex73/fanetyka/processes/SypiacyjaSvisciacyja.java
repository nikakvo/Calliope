// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.processes;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.alex73.fanetyka.config.ProcessCase;
import org.alex73.fanetyka.impl.Huk;
import org.alex73.fanetyka.impl.Huk.BAZAVY_HUK;
import org.alex73.fanetyka.impl.ProcessContext;

public class SypiacyjaSvisciacyja {
    static final String sypiacyja2svisciacyja_str = "ш/с, ж/з, дж/дз, ч/ц";
    static final String svisciacyja2sypiacyja_str = "т/ч, с/ш, з/ж, дз/дж, ц/ч";
    static final Map<BAZAVY_HUK, BAZAVY_HUK> sypiacyja2svisciacyja = new TreeMap<>();
    static final Map<BAZAVY_HUK, BAZAVY_HUK> svisciacyja2sypiacyja = new TreeMap<>();
    static {
        for (String p : sypiacyja2svisciacyja_str.split(",")) {
            p = p.trim();
            String[] ps = p.split("/");
            if (ps.length != 2) {
                throw new IllegalArgumentException(sypiacyja2svisciacyja_str);
            }
            BAZAVY_HUK h1 = BAZAVY_HUK.valueOf(ps[0]);
            BAZAVY_HUK h2 = BAZAVY_HUK.valueOf(ps[1]);
            sypiacyja2svisciacyja.put(h1, h2);
        }
        for (String p : svisciacyja2sypiacyja_str.split(",")) {
            p = p.trim();
            String[] ps = p.split("/");
            if (ps.length != 2) {
                throw new IllegalArgumentException(svisciacyja2sypiacyja_str);
            }
            BAZAVY_HUK h1 = BAZAVY_HUK.valueOf(ps[0]);
            BAZAVY_HUK h2 = BAZAVY_HUK.valueOf(ps[1]);
            svisciacyja2sypiacyja.put(h1, h2);
        }
    }

    @ProcessCase(name = "Пераход шыпячых перад свісцячымі (ва ўскосных склонах)", logCountBefore = 3, logCountAfter = 3)
    public boolean sycdz(Huk huk, ProcessContext context) {
        // Толькі калі пачатковая форма заканчваецца на "-ка" // FAN-58
        if (huk.wordContext != null && huk.wordContext.ka) {
            BAZAVY_HUK replaceTo = sypiacyja2svisciacyja.get(huk.bazavyHuk);
            huk.bazavyHuk = replaceTo;
            return true;
        }
        return false;
    }

    @ProcessCase(name = "Пераход свісцячых у шыпячыя", logCountBefore = 2, logCountAfter = 2)
    public boolean sv(Huk huk) {
        BAZAVY_HUK replaceTo = svisciacyja2sypiacyja.get(huk.bazavyHuk);
        huk.bazavyHuk = replaceTo;
        huk.miakki = 0;
        return true;
    }

    @ProcessCase(name = "Пераход шыпячых у свісцячыя", logCountBefore = 2, logCountAfter = 2)
    public boolean ss(Huk huk) {
        BAZAVY_HUK replaceTo = sypiacyja2svisciacyja.get(huk.bazavyHuk);
        huk.bazavyHuk = replaceTo;
        return true;
    }
}
