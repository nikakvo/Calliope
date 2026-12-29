// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.config;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.alex73.fanetyka.config.Case.Example;
import org.alex73.fanetyka.config.Case.HukCheck;
import org.alex73.fanetyka.impl.Huk;
import org.alex73.fanetyka.impl.ProcessRunner;

public class TsvConfig implements IConfig {
    private final String configName;
    private final List<String[]> lines = new ArrayList<>();
    private int lineIndex;
    public final Map<String, Case> cases = new TreeMap<>();
    // мапа назва->код для кожнай з'явы
    public final Map<String, String> case2code = new TreeMap<>();
    // мапа код->назва для кожнай з'явы
    public final Map<String, String> code2case = new TreeMap<>();
    public final List<String> casesOrder = new ArrayList<>();

    @Override
    public boolean reportRuleExecutionFail() {
        return true;
    }

    public TsvConfig(String name, InputStream in) throws Exception {
        this.configName = name;

        // каб зарэзерваваць назву з'явы "Мяккасць" і код "m"
        case2code.put("Мяккасць", "m");
        code2case.put("m", "Мяккасць");

        load(in);
    }

    private void load(InputStream in) throws Exception {
        try (BufferedReader rd = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String s;
            while ((s = rd.readLine()) != null) {
                lines.add(split(s));
            }
        }

        for (lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            String[] line = lines.get(lineIndex);
            if (line.length == 0 || line[0].trim().isEmpty()) {
                continue;
            } else if ("З'ява:".equals(line[0])) {
                readTask();
            } else {
                err(0, "Невядомы загаловак: " + line[0]);
            }
        }
    }

    @Override
    public List<Example> getExamples() {
        return new ArrayList<>();
    }

    private static final String[] TASK_HEADERS = new String[] { "Умовы:", "якія гукі", "апостраф", "прыстаўка+(прыстаўка ці корань)", "корань+корань",
            "мяжа слова", "злучок", "мяккасць - асіміляцыйная", "мяккасць - пазначаная", "націск" };

    private void readTask() throws Exception {
        Case t = new Case();

        // правяраем першы радок - назву з'явы
        String[] line = lines.get(lineIndex);
        if (!"З'ява:".equals(line[0].trim())) {
            err(0, "мусіць быць \"З'ява:\"");
        }
        if (line[1].trim().isEmpty()) {
            err(1, "мусіць быць назва з'явы");
        }
        String[] nameLine = line[1].trim().split("/");
        if (nameLine.length != 2) {
            err(1, "назва з'явы мусіць быць у фармаце 'назва/код'");
        }
        t.name = nameLine[0].trim();
        t.code = nameLine[1].trim();
        if (cases.put(t.name, t) != null) {
            err(1, "паўтараецца назва з'явы: " + t.name);
        }
        if (case2code.put(t.name, t.code) != null) {
            err(1, "паўтараецца назва з'явы ў case2code: " + t.name);
        }
        if (code2case.put(t.code, t.name) != null) {
            err(1, "паўтараецца код з'явы ў code2case: " + t.code);
        }
        casesOrder.add(t.name);
        lineIndex++;
        // правяраем другі радок - падрабязнасці
        line = lines.get(lineIndex);
        if (!"Падрабязнасці:".equals(line[0].trim())) {
            err(0, "мусіць быць \"Падрабязнасці:\"");
        }
        if (line[1].trim().isEmpty()) {
            err(1, "мусіць быць тэкст падрабязнасцяў");
        }
        t.details = line[1].trim();
        lineIndex++;
        // правяраем трэці радок - што адбываецца
        line = lines.get(lineIndex);
        if (!"Што адбываецца:".equals(line[0].trim())) {
            err(0, "мусіць быць \"Што адбываецца:\"");
        }
        if (line[1].trim().isEmpty()) {
            err(1, "мусіць быць тэкст што адбываецца");
        }
        t.changeDescription = line[1].trim();
        lineIndex++;

        // тут могуць быць каментары, дзе першы слупок - пусты
        while (lines.get(lineIndex)[0].trim().isEmpty()) {
            lineIndex++;
        }

        int columnAfter = parseTable(t);

        line = lines.get(lineIndex);
        for (int c = columnAfter; c < line.length; c++) {
            if (line[c].trim().isEmpty()) {
                continue;
            } else if ("Прыклады:".equals(line[c])) {
                parseExamples(t, c);
            } else {
                err(c, String.format("Мусяць быць прыклады, але ў запісана нешта іншае: '%s'", line[c]));
            }
        }

        lineIndex += TASK_HEADERS.length;
    }

    private int parseTable(Case t) {
        // правяраем радкі табліцы
        for (int i = 0; i < TASK_HEADERS.length; i++) {
            if (!lines.get(lineIndex + i)[0].equals(TASK_HEADERS[i])) {
                err(0, i, String.format("'%s', але чакаецца '%s'", lines.get(lineIndex + i)[0], TASK_HEADERS[i]));
            }
        }
        // ці ёсць пусты радок пасля табліцы ?
        if (lineIndex + TASK_HEADERS.length < lines.size()) {
            String[] lineAfter = lines.get(lineIndex + TASK_HEADERS.length);
            if (lineAfter.length > 0 && !lineAfter[0].trim().isEmpty()) {
                err(0, TASK_HEADERS.length + 1, "мусіць быць пусты радок");
            }
        }
        // чытаем ячэйкі
        int hukIndex = 1;
        Boolean byuHuk = null;
        HukCheck check = null;
        int c;
        for (c = 1; c < lines.get(lineIndex).length; c++) {
            String header = lines.get(lineIndex)[c];
            if (header.trim().isEmpty()) {
                // ці ўвесь слупок пусты ?
                for (int i = 0; i < TASK_HEADERS.length; i++) {
                    if (lines.get(lineIndex + i).length >= c && !lines.get(lineIndex + i)[c].trim().isEmpty()) {
                        err(c, i, "слупок пасля табліцы мусіць быць пусты");
                    }
                }
                c++;
                break;
            }
            if ("мяжа".equals(header)) {
                if (byuHuk == null) {
                    // мяжа перад першым гукам
                    t.borderCheckBefore = check = new HukCheck();
                } else if (!byuHuk.booleanValue()) {
                    // была мяжа
                    err(c, 0, "слупок мяжы пасля папярэдняга слупку мяжы");
                }
                readMultiMode(2, c, check.pasziel, Huk.PADZIEL_APOSTRAF);
                readMultiMode(3, c, check.pasziel, Huk.PADZIEL_PRYSTAUKA | Huk.PADZIEL_PRYNAZOUNIK);
                readMultiMode(4, c, check.pasziel, Huk.PADZIEL_KARANI);
                readMultiMode(5, c, check.pasziel, Huk.PADZIEL_SLOVY);
                readMultiMode(6, c, check.pasziel, Huk.PADZIEL_ZLUCOK);
                if (check.pasziel.maskYes != 0 && check.pasziel.maskNo != 0) {
                    err(c, 3, "Няправільная камбінацыя пазнак падзелаў");
                }
                byuHuk = false;
            } else if (("гук " + hukIndex).equals(header) || ("гук " + hukIndex + " (неабавязковы)").equals(header)) {
                if (byuHuk != null && byuHuk.booleanValue()) {
                    // быў гук
                    err(c, 0, "слупок гуку пасля папярэдняга слупку гуку");
                }
                t.checks.add(check = new HukCheck());
                check.which = readHuki(1, c);
                check.whichFunctions = new Predicate[check.which.length];
                for (int i = 0; i < check.which.length; i++) {
                    String w = check.which[i];
                    check.whichFunctions[i] = ProcessRunner.checkHukFactory(w);
                }
                readMultiMode(7, c, check.miakkasc, Huk.MIAKKASC_ASIMILACYJNAJA);
                readMultiMode(8, c, check.miakkasc, Huk.MIAKKASC_PAZNACANAJA);
                if (check.miakkasc.maskYes != 0 && check.miakkasc.maskNo != 0) {
                    err(c, 3, "Няправільная камбінацыя пазнак мяккасці");
                }
                check.nacisk = readMode(9, c);
                if (header.contains("неабавязковы")) {
                    check.optionalHuk = true;
                } else {
                    t.requiresHuks++;
                }
                byuHuk = true;
                hukIndex++;
            } else {
                err(c, "Няправільны загаловак - " + header);
            }
        }
        // захоўваем тэкст табліцы для вываду ў артыкул
        t.table = new String[TASK_HEADERS.length][];
        for (int i = 0; i < TASK_HEADERS.length; i++) {
            t.table[i] = new String[c - 1];
            for (int col = 0; col < c - 1; col++) {
                t.table[i][col] = lines.get(lineIndex + i)[col];
            }
        }

        boolean wasOptional = false;
        for (HukCheck hc : t.checks) {
            if (hc.optionalHuk) {
                wasOptional = true;
            } else if (wasOptional) {
                err(0, "Неабавязковы гук пасля абавязковага");
            }
        }

        return c;
    }

    private void parseExamples(Case t, int column) {
        for (int i = lineIndex + 1; i < lines.size(); i++) {
            String[] line = lines.get(i);
            try {
                if (line[column].trim().isEmpty()) {
                    break;
                }
            } catch (ArrayIndexOutOfBoundsException ex) {
            }
            Case.Example ex = new Case.Example();
            ex.caseName = t.name;
            ex.cell=new Cell(i, column);
            ex.word = line[column].trim();
            if (line.length > column + 1) {
                ex.expected = line[column + 1].trim();
            }
            if (line.length > column + 2 && !line[column + 2].trim().isEmpty()) {
                ex.ruleExecution = false;
            } else {
                ex.ruleExecution = true;
            }
            t.examples.add(ex);
        }
    }

    private String[] readHuki(int lineOffset, int column) {
        String value = lines.get(lineIndex + lineOffset)[column].trim();
        return value.trim().split("\\s+");
    }

    private Case.MODE readMode(int lineOffset, int column) {
        String value = lines.get(lineIndex + lineOffset)[column].trim();
        switch (value) {
        case "":
            return Case.MODE.DONT_CARE;
        case "так":
            return Case.MODE.YES;
        case "не":
            return Case.MODE.NO;
        case "-":
            return Case.MODE.ERROR;
        default:
            err(column, lineOffset, "направільная пазнака - " + value);
            return null;
        }
    }

    private void readMultiMode(int lineOffset, int column, Case.MultiMode multiMode, int mask) {
        String value = lines.get(lineIndex + lineOffset)[column].trim();
        switch (value) {
        case "":
            break;
        case "так":
            multiMode.maskYes |= mask;
            break;
        case "не":
            multiMode.maskNo |= mask;
            break;
        case "-":
            multiMode.maskError |= mask;
            break;
        default:
            err(column, lineOffset, "направільная пазнака - " + value);
        }
    }

    private static String[] split(String s) {
        int count = 1;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\t') {
                count++;
            }
        }
        String[] r = new String[count];
        int p = 0;
        int num = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == '\t') {
                r[num] = s.substring(p, i);
                num++;
                p = i + 1;
            }
        }
        r[num] = p < s.length() ? s.substring(p) : "";
        return r;
    }

    private void err(int column, String message) {
        err(column, 0, message);
    }

    private void err(int column, int lineOffset, String message) {
        throw new RuntimeException(String.format("Памылка ў канфігурацыі '%s#%d%c': %s", configName, 1 + lineIndex + lineOffset, (char) ('A' + column), message));
    }
}
