package com.leibnizphone

// Pure text helpers, free of Android types so they can be unit tested.

/** Characters a phone number may hold: "," is a 2 second pause, ";" waits for confirmation. */
fun dialable(text: CharSequence): String = text.filter { it in '0'..'9' || it in "+*#,;" }.toString()

/** Same number written with or without prefix and separators: compares the last nine digits. */
fun numberKey(number: String): String =
    number.takeWhile { it != ',' && it != ';' }.filter { it.isDigit() || it in "*#" }.takeLast(9)

/**
 * What to insert into [raw], and at which index, to obtain [formatted].
 * Null when [formatted] is not [raw] plus separators.
 */
fun insertions(raw: String, formatted: String): List<Pair<Int, Char>>? {
    var i = 0
    val out = mutableListOf<Pair<Int, Char>>()
    for (c in formatted) if (i < raw.length && c == raw[i]) i++ else out += i to c
    return out.takeIf { i == raw.length }
}

/** Contacts that look like the same person: same name first, then same number under different names. */
class Duplicates(val sameName: List<List<Long>>, val sameNumber: List<List<Long>>)

fun findDuplicates(names: Map<Long, String>, numbers: List<Pair<Long, String>>): Duplicates {
    val byName = names.entries.filter { it.value.isNotBlank() }
        .groupBy({ plain(it.value).trim() }, { it.key }).values.filter { it.size > 1 }
    // Each contact shows up in one group only, so merging a group never invalidates another.
    val used = byName.flatten().toMutableSet()
    val byNumber = numbers.map { (id, number) -> id to numberKey(number) }.filter { it.second.length >= 7 }
        .groupBy({ it.second }, { it.first }).values
        .mapNotNull { ids -> ids.distinct().filter { it !in used }.takeIf { it.size > 1 }?.also(used::addAll) }
    return Duplicates(byName, byNumber)
}

class Card(val name: String, val phones: List<String>, val emails: List<String>, val company: String)

/** Reads the contact inside a QR code: vCard, MECARD or a tel: link. Null for anything else. */
fun parseCard(text: String): Card? {
    if (text.startsWith("tel:", true)) return Card("", listOf(text.drop(4)), emptyList(), "")
    val vcard = text.startsWith("BEGIN:VCARD", true)
    val fields = when {
        vcard -> text.replace(Regex("\r?\n[ \t]"), "").lines()
        text.startsWith("MECARD:", true) -> text.drop(7).split(Regex("(?<!\\\\);"))
        else -> return null
    }.mapNotNull { line ->
        val key = line.substringBefore(':', "").substringBefore(';').substringAfter('.').uppercase()
        val value = line.substringAfter(':', "").replace(Regex("\\\\[nN]"), " ").replace(Regex("\\\\(.)"), "$1").trim()
        if (key.isEmpty() || value.isEmpty()) null else key to value
    }
    fun all(key: String) = fields.filter { it.first == key }.map { it.second }
    // Structured names are "surname;name" in a vCard and "surname,name" in a MECARD.
    val structured = all("N").firstOrNull()?.split(if (vcard) ';' else ',')
        ?.let { listOfNotNull(it.getOrNull(1), it.getOrNull(0)).filter(String::isNotBlank).joinToString(" ") { p -> p.trim() } }
    val card = Card(
        all("FN").firstOrNull() ?: structured.orEmpty(),
        all("TEL").map { it.removePrefix("tel:") }, all("EMAIL"),
        all("ORG").firstOrNull()?.trimEnd(';').orEmpty(),
    )
    return card.takeIf { it.name.isNotEmpty() || it.phones.isNotEmpty() || it.emails.isNotEmpty() }
}

private fun escape(text: String) = text.replace(Regex("([\\\\;,])"), "\\\\$1").replace("\n", "\\n")

/** Small vCard that fits in a QR code; the photo and the other fields are left out. */
fun toVcard(card: Card): String = buildList {
    add("BEGIN:VCARD")
    add("VERSION:3.0")
    add("N:;${escape(card.name)};;;")
    add("FN:${escape(card.name)}")
    card.phones.forEach { add("TEL:$it") }
    card.emails.forEach { add("EMAIL:${escape(it)}") }
    if (card.company.isNotEmpty()) add("ORG:${escape(card.company)}")
    add("END:VCARD")
}.joinToString("\r\n")

/** "1:02:03" or "2:03". */
fun clock(seconds: Long): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)

private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

/** True when every word of [query] starts a word of [name], ignoring case and accents. */
fun matchesName(name: String, query: String): Boolean {
    val words = plain(name).split(NOT_WORD)
    return plain(query).split(NOT_WORD).filter { it.isNotEmpty() }
        .let { parts -> parts.isNotEmpty() && parts.all { part -> words.any { it.startsWith(part) } } }
}
