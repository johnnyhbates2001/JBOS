package dev.jbos.domain

import dev.jbos.domain.rules.Profile
import dev.jbos.domain.rules.Profiles
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ProfilesTest {
    @Test
    fun `the household keeps the plain account id`() {
        assertEquals("acc", Profiles.libraryId("acc", Profile.HOUSEHOLD_ID))
        assertEquals("acc#p3", Profiles.libraryId("acc", 3))
    }

    @Test
    fun `nothing saved means just the household`() {
        assertEquals(listOf(Profile.HOUSEHOLD), Profiles.decode(null))
        assertEquals(listOf(Profile.HOUSEHOLD), Profiles.decode(""))
    }

    @Test
    fun `profiles survive a round trip, household first`() {
        val list = Profiles.add(Profiles.add(Profiles.decode(null), "Sam")!!, "Alex | B")!!
        val back = Profiles.decode(Profiles.encode(list))
        assertEquals(list, back)
        assertEquals(listOf("Household", "Sam", "Alex   B"), back.map { it.name })
        assertEquals(listOf(0L, 1L, 2L), back.map { it.id })
    }

    @Test
    fun `new profiles take an unused colour and the next id`() {
        val list = Profiles.add(Profiles.decode(null), "Sam")!!
        assertEquals(1, list.last().colorIndex)
        val gone = list.filterNot { it.id == 1L }
        assertEquals(1L, Profiles.add(gone, "Jo")!!.last().id)
    }

    @Test
    fun `blank names and too many profiles are refused`() {
        assertNull(Profiles.add(Profiles.decode(null), "   "))
        var list = Profiles.decode(null)
        repeat(Profiles.MAX_PROFILES - 1) { list = Profiles.add(list, "P$it")!! }
        assertNull(Profiles.add(list, "One more"))
    }

    @Test
    fun `bad lines are skipped`() {
        assertEquals(listOf(Profile.HOUSEHOLD, Profile(4, "Ok", 2)), Profiles.decode("x|1|Bad\n0|1|Fake household\n4|2|Ok\nbroken"))
    }
}
