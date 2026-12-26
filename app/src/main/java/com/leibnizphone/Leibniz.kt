package com.leibnizphone

import java.text.Normalizer

// Leibniz phonetic conversion, read with Italian pronunciation.
// Vowels (and h, y) carry no digit; a sound repeated without a vowel in between counts once.

/** Keypad hints, shown under each digit when enabled in settings. */
val SOUNDS = mapOf(
    '1' to "T D", '2' to "N GN", '3' to "M", '4' to "R", '5' to "L GL",
    '6' to "C G", '7' to "CH GH", '8' to "F V", '9' to "P B", '0' to "S Z SC",
)

// Compiled once: they run for every word of the address book.
private val DOUBLES = Regex("(.)\\1+")
private val MARKS = Regex("\\p{Mn}|['’]")
private val NOT_LETTERS = Regex("[^a-z]+")

private fun soft(c: Char?) = c == 'e' || c == 'i'

/** Digits of one lowercase, accent-free word. */
fun encodeWord(word: String): String {
    val w = word.replace(DOUBLES, "$1").replace("cq", "q") // caffe -> cafe, acqua -> aqua
    val out = StringBuilder()
    var prev: Char? = null // last digit, forgotten once a vowel separates two sounds
    var i = 0
    while (i < w.length) {
        val n = w.getOrNull(i + 1)
        val n2 = w.getOrNull(i + 2)
        var len = 1
        val digits = when (w[i]) {
            't', 'd' -> "1"
            'n' -> "2"
            'm' -> "3"
            'r' -> "4"
            'l' -> "5"
            'f', 'v', 'w' -> "8"
            'b' -> "9"
            'p' -> if (n == 'h') { len = 2; "8" } else "9" // philip = filip
            'z' -> "0"
            's' -> { if (n == 'c' && soft(n2)) len = 2; "0" } // sce, sci: one sound
            'c' -> when {
                n == 'h' -> { len = 2; "7" }
                soft(n) -> "6"
                else -> "7"
            }
            'g' -> when {
                n == 'n' -> { len = 2; "2" }
                n == 'l' && n2 == 'i' -> { len = 2; "5" }
                n == 'h' -> { len = 2; "7" }
                soft(n) -> "6"
                else -> "7"
            }
            'j' -> "6" // ponytail: read as in Jessica; Jacopo-style j (= i) would need alternative codes
            'k', 'q' -> "7"
            'x' -> "70"
            'h' -> ""
            else -> { prev = null; "" } // vowel
        }
        for (d in digits) if (d != prev) { out.append(d); prev = d }
        i += len
    }
    return out.toString()
}

/** Lowercase without accents and apostrophes: Nicolò -> nicolo, D'Auria -> dauria. */
fun plain(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

/** Code of a full name read from each word onward: "Mirco De Piola" -> [347195, 195, 95]. */
fun suffixCodes(name: String): List<String> {
    val codes = plain(name)
        .split(NOT_LETTERS)
        .filter { it.isNotEmpty() }
        .map(::encodeWord)
    return codes.indices.map { codes.drop(it).joinToString("") }
}

data class Contact(val name: String, val number: String, val label: String, val id: Long = 0, val photo: String? = null) {
    val codes = suffixCodes(name)
}

/** Contacts whose name, from any word on, starts with [digits]; exact matches first. */
fun List<Contact>.matching(digits: String): List<Contact> =
    if (digits.isEmpty()) emptyList()
    else filter { c -> c.codes.any { it.startsWith(digits) } }.sortedBy { digits !in it.codes }
