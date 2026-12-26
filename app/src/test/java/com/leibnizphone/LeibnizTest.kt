package com.leibnizphone

import org.junit.Assert.assertEquals
import org.junit.Test

class LeibnizTest {
    @Test
    fun words() {
        mapOf(
            "caffe" to "78", "zucchero" to "074", "marco" to "347", "piola" to "95",
            "chiara" to "74", "giovanni" to "682", "ciao" to "6", "gnocchi" to "27",
            "figlio" to "85", "gloria" to "754", "scuola" to "075", "pesce" to "90",
            "schiena" to "072", "sciarra" to "04", "acqua" to "7", "ricci" to "46",
            "massimo" to "303", "luigi" to "56", "agnese" to "20", "jack" to "67",
            "philip" to "859", "alex" to "570", "pepe" to "99",
        ).forEach { (word, code) -> assertEquals(word, code, encodeWord(word)) }
    }

    @Test
    fun names() {
        assertEquals(listOf("347195", "195", "95"), suffixCodes("Mirco De PIOLA"))
        assertEquals(listOf("27514", "14"), suffixCodes("Nicolò D'Auria"))
        assertEquals(listOf("2139"), suffixCodes("3inTempo"))
    }

    @Test
    fun matching() {
        val contacts = listOf("Mirco De Piola", "Mirko", "Pepe").map { Contact(it, "", "") }
        assertEquals(listOf("Mirko", "Mirco De Piola"), contacts.matching("347").map { it.name })
        assertEquals(listOf("Mirco De Piola", "Pepe"), contacts.matching("9").map { it.name })
        assertEquals(emptyList<Contact>(), contacts.matching(""))
        assertEquals(emptyList<Contact>(), contacts.matching("+39"))
    }
}
