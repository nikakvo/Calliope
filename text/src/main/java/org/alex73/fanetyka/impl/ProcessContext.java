// Part of BelG2P, https://github.com/Belarus/BelG2P, copyright Aleś Bułojčyk and contributors, LGPL-3.0.
// Changed for Calliope: no logs and no debugging, words from a compact list, runs on Android 10.
package org.alex73.fanetyka.impl;

import java.util.List;

public class ProcessContext {
    public List<Huk> huki;
    public int currentPosition;

    public String dump(int logCount) {
        StringBuilder o = new StringBuilder();
        for (int i = currentPosition; i < huki.size() && logCount > 0; i++, logCount--) {
            o.append(huki.get(i).toString());
        }
        return o.toString();
    }

    @Override
    public String toString() {
        return huki.subList(0, currentPosition) + " + " + huki.subList(currentPosition, huki.size());
    }

    public void vydalicPierad(int offsetFromCurrent) {
        int pos = currentPosition + offsetFromCurrent;
        huki.get(pos).zychodnyjaLitary = huki.get(pos - 1).zychodnyjaLitary + huki.get(pos).zychodnyjaLitary;
        huki.remove(pos - 1);
    }

    public void vydalicPasla(int offsetFromCurrent) {
        int pos = currentPosition + offsetFromCurrent;
        huki.get(pos).zychodnyjaLitary = huki.get(pos).zychodnyjaLitary + huki.get(pos + 1).zychodnyjaLitary;
        huki.get(pos).padzielPasla = huki.get(pos + 1).padzielPasla | huki.get(pos).padzielPasla;
        huki.remove(pos + 1);
    }

    public void dadac(int offsetFromCurrent, Huk huk) {
        int pos = currentPosition + offsetFromCurrent;
        huki.add(pos, huk);
    }
}
