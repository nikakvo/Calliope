// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

import java.io.ByteArrayInputStream;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.alex73.fanetyka.config.CaseCross;
import org.alex73.fanetyka.config.TsvCrossConfig;
import org.alex73.fanetyka.impl.str.ToStringIPA;

public class ProcessCrossRunner {
    public static final String DEBUG_NAME = "Мяккасць";

    public final Class<?> processType;
    public final TsvCrossConfig config;

    public ProcessCrossRunner(Class<?> process, Map<String, byte[]> configs) throws Exception {
        this.processType = process;
        String processName = process.getSimpleName();
        config = new TsvCrossConfig(processName, new ByteArrayInputStream(configs.get(processName)));
    }

    public boolean isConfigExists() {
        return config != null;
    }

    /**
     * Для кожнай табліцы праходзіць па ўсіх гуках.
     */
    public void process(Fanetyka3 instance) throws Exception {
        CaseCross ca = config.cross;
        // ад канца да пачатка
        for (int pos = instance.huki.size() - 2; pos >= 0; pos--) {
            Huk h1 = instance.huki.get(pos);
            Huk h2 = instance.huki.get(pos + 1);


            if (!check(h1, h2)) {
                continue;
            }

            CaseCross.TypZmiahcennia zm = ca.values.get(h1.bazavyHuk).get(h2.bazavyHuk);
            if (zm.zmiahcajecca) {
                if (miazaSlou(h1, h2)) {
                    if (zm.pierakrocvajeMiezySlou) {
                        setMiakkasc(instance, h1, h2);
                    }
                } else if (miazaUsiaredzinieSlova(h1, h2)) {
                    if (zm.pierakrocvajeMiezyUsizredzinieSlova) {
                        setMiakkasc(instance, h1, h2);
                    }
                } else {
                    setMiakkasc(instance, h1, h2);
                }
            }
        }
    }

    private void setMiakkasc(Fanetyka3 instance, Huk h1, Huk h2) {
        h1.miakki = Huk.MIAKKASC_ASIMILACYJNAJA;
    }

    /**
     * Правяраем гукі на адпаведнасць агульным умовам.
     */
    public static boolean check(Huk h1, Huk h2) {
        // гук 2 мусіць быць мяккі
        if (h2.miakki == 0) {
            return false;
        }
        // гук 1 не мусіць быць ужо мяккі
        if (h1.miakki != 0) {
            return false;
        }
        return true;
    }

    public static boolean miazaUsiaredzinieSlova(Huk h1, Huk h2) {
        // ці ёсць мяжа ?
        switch (h1.padzielPasla) {
        case Huk.PADZIEL_KARANI:// TODO зліць межы ?
        case Huk.PADZIEL_PRYSTAUKA:
        case Huk.PADZIEL_PRYNAZOUNIK:
        case Huk.PADZIEL_APOSTRAF:
            return true;
        }
        return false;
    }

    public static boolean miazaSlou(Huk h1, Huk h2) {
        // ці ёсць мяжа ?
        switch (h1.padzielPasla) {
        case Huk.PADZIEL_ZLUCOK:
        case Huk.PADZIEL_SLOVY:
            return true;
        }
        return false;
    }
}
