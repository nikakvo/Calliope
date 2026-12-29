// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.processes;

import org.alex73.fanetyka.config.ProcessCase;
import org.alex73.fanetyka.impl.Huk;
import org.alex73.fanetyka.impl.Huk.BAZAVY_HUK;

public class Pazicyjnyja {
    @ProcessCase(name = "Білабіяльны 'в'", logCountBefore = 1, logCountAfter = 1)
    public boolean b(Huk huk) {
        huk.bazavyHuk = BAZAVY_HUK.β;
        return true;
    }

    @ProcessCase(name = "Пераход 'ф'->'ў' перад звонкім пасля галоснага", logCountBefore = 3, logCountAfter = 3)
    public boolean fh(Huk huk1, Huk huk2) {
        huk2.bazavyHuk = BAZAVY_HUK.ў;
        return true;
    }

    @ProcessCase(name = "Пераход 'ф'->'в' перад звонкім пасля зычнага", logCountBefore = 3, logCountAfter = 3)
    public boolean fz(Huk huk1, Huk huk2) {
        huk2.bazavyHuk = BAZAVY_HUK.в;
        return true;
    }

    @ProcessCase(name = "Губна-зубны 'м'", logCountBefore = 1, logCountAfter = 1)
    public boolean m(Huk huk) {
        huk.bazavyHuk = BAZAVY_HUK.ɱ;
        return true;
    }
}
