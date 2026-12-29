// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.utils;

import java.io.StringReader;
import java.util.Arrays;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Stream;

public class ReadResource {
    /** Gives the text of a rule file by its name. Set before the first use of the rules. */
    public static volatile Function<String, String> source;

    public static String text(String name) {
        String s = source.apply(name);
        if (s == null) {
            throw new IllegalStateException(name);
        }
        return s;
    }

    /**
     * Радкі тэкставага файла. Прапускае пустыя радкі і часткі, што пачынаюцца з '#'.
     */
    public static Stream<String> readLines(String name) {
        return Arrays.stream(text(name).split("\n")).map(s -> s.replaceAll("#.*", "").trim()).filter(s -> !s.isEmpty());
    }

    public static Properties readProperties(String name) {
        Properties props = new Properties();
        try {
            props.load(new StringReader(text(name)));
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
        return props;
    }
}
