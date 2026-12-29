// Calliope - offline text-to-speech engine
// Copyright (C) 2026 Tears Burn
// SPDX-License-Identifier: GPL-3.0-or-later
package com.nikakvo.calliope.text

/** Marks of all scripts that end a sentence or a clause. */
object Marks {
    /** Danda and double danda of the scripts of India, the Meitei and Santali ones, full stop and question mark of Urdu and Arabic: no other use, often no space behind. */
    const val INDIC_ARABIC_ENDS = "\u0964\u0965\uABEB\u1C7E\u1C7F\u06D4\u061F"
    const val WIDE_ENDS = "\u3002\uFF01\uFF1F"
    const val SENTENCE = ".!?\u2026$WIDE_ENDS$INDIC_ARABIC_ENDS"
    const val CLAUSE = ",;:\u060C\u061B\uFF0C\uFF1B\uFF1A\u3001"
}
