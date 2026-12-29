// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.alex73.fanetyka.processes.AhlusennieAzvancennie;
import org.alex73.fanetyka.processes.Miakkasc;
import org.alex73.fanetyka.processes.Pazicyjnyja;
import org.alex73.fanetyka.processes.Prypadabniennie;
import org.alex73.fanetyka.processes.Sprascennie;
import org.alex73.fanetyka.processes.SypiacyjaSvisciacyja;
import org.alex73.fanetyka.processes.Redukavanyja;
import org.alex73.fanetyka.processes.UstaunyJ;
import org.alex73.fanetyka.utils.ReadResource;

/**
 * Configuration class for Fanetyka processes. This class initializes and
 * manages various phonetic processes and their configurations.
 */
public class FanetykaConfig {
    protected final WordBase words;
    protected final ProcessRunner processUstaunyJ;
    protected final ProcessCrossRunner processMiakkasc;
    protected final ProcessRunner processSprascennie;
    protected final ProcessRunner processPrypadabniennie;
    protected final ProcessRunner processAhlusennieAzvancennie;
    protected final ProcessRunner processSypiacyjaSvisciacyja;
    protected final ProcessRunner processRedukavanyja;
    protected final ProcessRunner processPazicyjnyja;

    public FanetykaConfig(WordBase words) throws Exception {
        this.words = words;
        Map<String, byte[]> configs = new HashMap<>();
        for (String name : new String[] { "UstaunyJ", "Miakkasc", "Sprascennie", "Prypadabniennie", "AhlusennieAzvancennie", "SypiacyjaSvisciacyja", "Redukavanyja", "Pazicyjnyja" }) {
            configs.put(name, ReadResource.text(name + ".tsv").getBytes(StandardCharsets.UTF_8));
        }
        processUstaunyJ = new ProcessRunner(UstaunyJ.class, configs);
        processMiakkasc = new ProcessCrossRunner(Miakkasc.class, configs);
        processSprascennie = new ProcessRunner(Sprascennie.class, configs);
        processPrypadabniennie = new ProcessRunner(Prypadabniennie.class, configs);
        processAhlusennieAzvancennie = new ProcessRunner(AhlusennieAzvancennie.class, configs);
        processSypiacyjaSvisciacyja = new ProcessRunner(SypiacyjaSvisciacyja.class, configs);
        processRedukavanyja = new ProcessRunner(Redukavanyja.class, configs);
        processPazicyjnyja = new ProcessRunner(Pazicyjnyja.class, configs);
    }
}
