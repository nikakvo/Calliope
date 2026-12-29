// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.alex73.fanetyka.impl.Huk.BAZAVY_HUK;
import org.alex73.fanetyka.impl.str.IPAReader;
import org.alex73.fanetyka.impl.str.ToStringIPA;
import org.alex73.fanetyka.utils.Amohrafy;
import org.alex73.fanetyka.utils.ReadResource;
import org.alex73.fanetyka.utils.StressUtils;

/**
 * Гэты клас адказвае за нармалізацыю слова і выцягванне дадатковай інфармацыі
 * пра слова(націскі, межы) з граматычнай базы.
 */
public class WordInitialConverter {
    public static final String usie_naciski = StressUtils.STRESS_CHAR + "\u00B4";
    public static final String usie_apostrafy = StressUtils.APOSTRAF + "\'\u2019";

    private final WordBase base;
    public String word;
    private final WordInitialConverter nextWord;
    private boolean appendToNextWord;
    protected List<Huk> huki;
    private WordContext wordContext = new WordContext();

    public WordInitialConverter(WordBase base, String wordToProcess, WordInitialConverter nextWord) {
        this.base = base;
        this.word = wordToProcess;
        this.nextWord = nextWord;
        wordContext.word = wordToProcess;

        zamienaSimvalau();
        fanetykaBazy();
        if (huki == null) { // фанетыка не ўзялася з базы
            String wlower = word.toLowerCase();
            if (wlower.equals("ў") || NIENACISKNYJA.contains(wlower)) {
                // Простыя ненаціскныя словы - не бяром націск і прыстаўкі з базы.
            } else {
                // Звычайныя словы - глядзім базу.
                word = zBazy(word);
            }
            checkNextWord();
            stvarajemBazavyjaHuki();
        }
    }

    /**
     * This method fixes stress chars and apostrophes to correct char code. Also, it
     * retrieves debug positions.
     */
    private void zamienaSimvalau() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c == '(') {
                // skipped
            } else if (c == ')') {
                // skipped
            } else {
                if (usie_apostrafy.indexOf(c) >= 0) {
                    c = StressUtils.APOSTRAF;
                }
                if (usie_naciski.indexOf(c) >= 0) {
                    c = StressUtils.STRESS_CHAR;
                }
                s.append(c);
            }
        }
        word = s.toString();
        String amohraf = Amohrafy.resolveAmohraf(word);
        if (amohraf != null) {
            word = amohraf;
        }
    }

    private void checkNextWord() {
        if (nextWord != null) {
            String wl = StressUtils.unstress(word.toLowerCase());
            switch (wl) {
            case "не":
            case "без":
            case "праз":
            case "з":
                appendToNextWord = true;
                break;
            }
        }
    }

    /**
     * Канвэртуем літары ў базавыя гукі, ўлічваючы дж/дз як адзін гук і пазначаючы
     * мяккі знак як мяккасьць папярэдняга гуку.
     */
    void stvarajemBazavyjaHuki() {
        huki = new ArrayList<>();
        String wl = word.toLowerCase();
        Huk papiaredniHuk = null;
        for (int i = 0; i < wl.length(); i++) {
            char c = wl.charAt(i);
            Huk novyHuk = null;
            switch (c) {
            case 'а':
                novyHuk = new Huk("а", BAZAVY_HUK.а);
                break;
            case 'б':
                novyHuk = new Huk("б", BAZAVY_HUK.б);
                break;
            case 'в':
                novyHuk = new Huk("в", BAZAVY_HUK.в);
                break;
            case 'г':
                novyHuk = new Huk("г", BAZAVY_HUK.г);
                break;
            case 'ґ':
                novyHuk = new Huk("ґ", BAZAVY_HUK.ґ);
                break;
            case 'д':
                novyHuk = new Huk("д", BAZAVY_HUK.д);
                break;
            case 'е':
                novyHuk = new Huk("е", BAZAVY_HUK.э);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case 'ё':
                novyHuk = new Huk("ё", BAZAVY_HUK.о);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case 'ж':
                if (papiaredniHuk != null && "д".equals(papiaredniHuk.zychodnyjaLitary) && papiaredniHuk.padzielPasla == 0) {
                    // дж
                    papiaredniHuk.zychodnyjaLitary = "дж";
                    papiaredniHuk.bazavyHuk = BAZAVY_HUK.дж;
                } else {
                    novyHuk = new Huk("ж", BAZAVY_HUK.ж);
                }
                break;
            case 'з':
                if (papiaredniHuk != null && "д".equals(papiaredniHuk.zychodnyjaLitary) && papiaredniHuk.padzielPasla == 0) {
                    // дз
                    papiaredniHuk.zychodnyjaLitary = "дз";
                    papiaredniHuk.bazavyHuk = BAZAVY_HUK.дз;
                } else {
                    novyHuk = new Huk("з", BAZAVY_HUK.з);
                }
                break;
            case 'і':
                novyHuk = new Huk("і", BAZAVY_HUK.і);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case 'й':
                novyHuk = new Huk("й", BAZAVY_HUK.j);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case 'к':
                novyHuk = new Huk("к", BAZAVY_HUK.к);
                break;
            case 'л':
                novyHuk = new Huk("л", BAZAVY_HUK.л);
                break;
            case 'м':
                novyHuk = new Huk("м", BAZAVY_HUK.м);
                break;
            case 'н':
                novyHuk = new Huk("н", BAZAVY_HUK.н);
                break;
            case 'о':
                novyHuk = new Huk("о", BAZAVY_HUK.о);
                break;
            case 'п':
                novyHuk = new Huk("п", BAZAVY_HUK.п);
                break;
            case 'р':
                novyHuk = new Huk("р", BAZAVY_HUK.р);
                break;
            case 'с':
                novyHuk = new Huk("с", BAZAVY_HUK.с);
                break;
            case 'т':
                novyHuk = new Huk("т", BAZAVY_HUK.т);
                break;
            case 'у':
                novyHuk = new Huk("у", BAZAVY_HUK.у);
                break;
            case 'ў':
                novyHuk = new Huk("ў", BAZAVY_HUK.ў);
                break;
            case 'ф':
                novyHuk = new Huk("ф", BAZAVY_HUK.ф);
                break;
            case 'х':
                novyHuk = new Huk("х", BAZAVY_HUK.х);
                break;
            case 'ц':
                novyHuk = new Huk("ц", BAZAVY_HUK.ц);
                break;
            case 'ч':
                novyHuk = new Huk("ч", BAZAVY_HUK.ч);
                break;
            case 'ш':
                novyHuk = new Huk("ш", BAZAVY_HUK.ш);
                break;
            case 'ы':
                novyHuk = new Huk("ы", BAZAVY_HUK.ы);
                break;
            case 'ь':
                if (papiaredniHuk != null) {
                    papiaredniHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                }
                break;
            case 'э':
                novyHuk = new Huk("э", BAZAVY_HUK.э);
                break;
            case 'ю':
                novyHuk = new Huk("ю", BAZAVY_HUK.у);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case 'я':
                novyHuk = new Huk("я", BAZAVY_HUK.а);
                novyHuk.miakki = Huk.MIAKKASC_PAZNACANAJA;
                break;
            case StressUtils.APOSTRAF:
                if (papiaredniHuk != null) {
                    papiaredniHuk.padzielPasla |= Huk.PADZIEL_APOSTRAF;
                }
                break;
            case '/':
                // у базе так пазначаецца прыстаўка
                if (papiaredniHuk != null) {
                    papiaredniHuk.padzielPasla |= Huk.PADZIEL_PRYSTAUKA;
                }
                break;
            case '|':
                // у базе так пазначаецца мяжа ў двухкаранёвых словах
                if (papiaredniHuk != null) {
                    papiaredniHuk.padzielPasla |= Huk.PADZIEL_KARANI;
                }
                break;
            case '{':
            case '}':
                // Інтэрфікс - ніякіх падзелаў не робіцца, інтэрфікс у базе толькі на будучыню.
                break;
            case '-':
                // злучок
                if (papiaredniHuk != null) {
                    papiaredniHuk.padzielPasla |= Huk.PADZIEL_ZLUCOK;
                }
                break;
            case StressUtils.STRESS_CHAR:
            case '+':
                if (papiaredniHuk == null || !Huk.halosnyja.contains(papiaredniHuk.bazavyHuk) || papiaredniHuk.padzielPasla == Huk.PADZIEL_ZLUCOK
                        || papiaredniHuk.padzielPasla == Huk.PADZIEL_SLOVY) {
                    if (!Huk.SKIP_ERRORS) {
                        throw new RuntimeException("Няправільная пазнака націску - пасля " + papiaredniHuk);
                    }
                }
                papiaredniHuk.stress = true;
                break;
            default:
                if (!Huk.SKIP_ERRORS) {
                    throw new RuntimeException("Невядомая літара: " + c);
                }
            }
            if (novyHuk != null) {
                novyHuk.wordContext = wordContext;
                huki.add(novyHuk);
                papiaredniHuk = novyHuk;
            }
        }
        if (!huki.isEmpty()) {
            huki.get(huki.size() - 1).padzielPasla |= Huk.PADZIEL_SLOVY;
            if (nextWord != null) {
                if (appendToNextWord) {
                    huki.get(huki.size() - 1).padzielPasla |= Huk.PADZIEL_PRYNAZOUNIK;
                }
            }
        }
    }

    /**
     * Калі ў базе прапісана адмысловая фанетыка для слова - выкарыстоўваем яе.
     */
    void fanetykaBazy() {
        if (word.indexOf('ґ') > 0 || word.indexOf('Ґ') > 0) {
            // калі ў слове ёсць 'ґ' - шукаем фанетыку ўсё ж для 'г'
            word = word.toLowerCase().replace('ґ', 'г'); // TODO - толькі для пошуку фанетыкі і па базе. калі не знайшлі - захоўваем ґ
        }
        String fan = base.pronunciation(StressUtils.unstress(word).toLowerCase());
        if (fan == null) {
            return;
        }
        huki = IPAReader.parseIpa(fan);
        huki.get(huki.size() - 1).padzielPasla |= Huk.PADZIEL_SLOVY;
    }

    /**
     * Узяць слова з базы, калі ёсць.
     */
    String zBazy(String w) {
        boolean pacatakUKarotki = word.toLowerCase().startsWith("ў");// слова пачынаецца на 'ў'

        // шукаем усе падобныя формы з базы
        WordBase.Word asnounaja = null;
        String key = StressUtils.unstress(word).toLowerCase().replace('ґ', 'г');
        if (key.startsWith("ў")) {
            key = "у" + key.substring(1);
        }
        for (WordBase.Word found : base.find(key)) {
            if (compareWord(word, found)) {
                wordContext.ka |= found.ka;
                if (asnounaja == null) {
                    asnounaja = found;
                    wordContext.keepsI = found.keepsI;
                }
            }
        }

        if (asnounaja == null) {
            // не знайшлі ў базе - прастаўляем націскі на о, ё
            int p = w.indexOf('о');
            if (p < 0) {
                p = w.indexOf('ё');
            }
            if (p >= 0) {
                w = w.substring(0, p + 1) + StressUtils.STRESS_CHAR + w.substring(p + 1);
            } else if (!StressUtils.hasStress(w) && StressUtils.syllCount(w) == 1) {
                // пазначаем націск у аднаскладовых
                w = StressUtils.setStressFromStart(w, 0);
            }
        } else {
            w = asnounaja.form; // нават калі прыстаўкі не вызначаныя, могуць быць змены фанетыкі
            if (!StressUtils.hasStress(w) && StressUtils.syllCount(w) == 1) {
                // пазначаем націск у аднаскладовых
                w = StressUtils.setStressFromStart(w, 0);
            }
        }

        if (asnounaja == null || !asnounaja.bordersKnown) {
            // пазначаем найбольш распаўсюджаныя прыстаўкі, калі ў базе няма інфармацыі
            String wUnstressed = StressUtils.unstress(w);
            String wUnstressedLowerCase = wUnstressed.toLowerCase();
            for (Prystauka p : PRYSTAUKI) {
                if (wUnstressedLowerCase.startsWith(p.beg) && wUnstressedLowerCase.length() > p.beg.length()) {
                    int skipLength = p.result.replaceAll("[/\\|{}]", "").length();

                    if (p.result.endsWith("/")) {
                        // гэта прыстаўка - правяраем, ці магчымая яна ў гэтым слове
                        char nextLetter = skipLength < wUnstressedLowerCase.length() ? wUnstressedLowerCase.charAt(skipLength) : '\0';
                        char nextLetter2 = skipLength + 1 < wUnstressedLowerCase.length() ? wUnstressedLowerCase.charAt(skipLength + 1) : '\0';
                        if (p.beg.endsWith("й")) {
                            // прыстаўка
                        } else if (nextLetter == StressUtils.APOSTRAF
                                && (nextLetter2 == 'е' || nextLetter2 == 'ё' || nextLetter2 == 'ю' || nextLetter2 == 'я')) {
                            // прыстаўкі перад еёюя - толькі калі ёсць апостраф, але калі прыстаўка не на -й
                            // і выпадае з гэтага раду, бо ёсць заінелы. але заезджаны
                            // прыстаўка
                        } else if (nextLetter == 'е' || nextLetter == 'ё' || nextLetter == 'ю' || nextLetter == 'я') {
                            continue;
                        }
                    }

                    if (p.result.isEmpty()) {
                    } else {
                        w = StressUtils.setUsuallyStress(w);
                        boolean[] stresses = StressUtils.getStressMap(w);
                        wUnstressed = p.result + wUnstressed.substring(skipLength);
                        w = StressUtils.applyStressMap(wUnstressed, stresses);
                    }
                    break;
                }
            }
        }

        // калі слова пычынаецца з прыстаўкі са злучком, мяняем злучок на '/' каб
        // апрацоўвалася як падзел прыстаўкі, а не злучок
        String wUnstressedLowerCase = StressUtils.unstress(w).toLowerCase();
        for (String pr : PRYSTAUKI_ZLUCOK) {
            if (wUnstressedLowerCase.startsWith(pr)) {
                w = w.replaceFirst("\\-", "/");
            }
        }

        // аднаўляем 'ў' калі было
        if (pacatakUKarotki && w.startsWith("у")) {
            w = "ў" + w.substring(1); // малая літара
        } else if (pacatakUKarotki && w.startsWith("У")) {
            w = "Ў" + w.substring(1); // вялікая літара
        }

        return w;
    }

    /**
     * Параўноўвае слова з формай з базы каб вызначыць - ці яны супадаюць.
     */
    private static boolean compareWord(String inputWord, WordBase.Word found) {
        if (found.capital && !Character.isUpperCase(inputWord.charAt(0))) {
            return false;
        }
        // націскі, якія ёсць у слове, мусяць быць і ў форме
        int ig = 0;
        String form = found.written;
        for (int ii = 0; ii < inputWord.length(); ii++) {
            boolean stress = inputWord.charAt(ii) == StressUtils.STRESS_CHAR;
            if (ig < form.length() && form.charAt(ig) == StressUtils.STRESS_CHAR) {
                ig++;
                if (stress) {
                    continue;
                }
            } else if (stress) {
                return false;
            }
            ig++;
        }
        return true;
    }

    static class Prystauka implements Comparable<Prystauka> {
        String beg;
        String result;

        @Override
        public int compareTo(Prystauka o) {
            return o.beg.length() - beg.length();
        }

        @Override
        public String toString() {
            return beg + "=" + result;
        }
    }

    static final List<Prystauka> PRYSTAUKI;
    static final List<String> PRYSTAUKI_ZLUCOK;
    static final Set<String> NIENACISKNYJA;

    static {
        Pattern RE_P = Pattern.compile("(.+)=(.*)");
        Pattern RE_N = Pattern.compile("[A-Z]/(.+)");

        PRYSTAUKI = ReadResource.readLines("prystauki.txt").map(s -> {
            Matcher m = RE_P.matcher(s);
            if (!m.matches()) {
                throw new ExceptionInInitializerError(s);
            }
            Prystauka p = new Prystauka();
            p.beg = m.group(1).trim();
            p.result = m.group(2).trim();
            if (!p.result.equals("?")) {
                return p;
            } else {
                return null;
            }
        }).filter(p -> p != null).sorted().collect(Collectors.toList());

        PRYSTAUKI_ZLUCOK = ReadResource.readLines("prystauki_zlucok.txt").collect(Collectors.toList());

        NIENACISKNYJA = ReadResource.readLines("nienacisknyja.txt").map(s -> {
            Matcher m = RE_N.matcher(s);
            if (!m.matches()) {
                throw new ExceptionInInitializerError(s);
            }
            return m.group(1);
        }).collect(Collectors.toSet());
    }
}
