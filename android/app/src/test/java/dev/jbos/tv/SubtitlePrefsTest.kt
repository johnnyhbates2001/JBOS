package dev.jbos.tv

import dev.jbos.data.store.SettingsStore
import dev.jbos.data.store.SubtitlePrefs
import dev.jbos.data.store.SubtitleSize
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Subtitle and audio choices are remembered between movies: off, on in a language, or on for unlabelled tracks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubtitlePrefsTest {
    @Test
    fun subtitleChoice_roundTrips() = runBlocking {
        val store = SettingsStore(RuntimeEnvironment.getApplication())
        assertEquals(SubtitlePrefs(), store.subtitles.first()) // off by default, medium text

        store.setSubtitles(enabled = true, language = "en")
        assertEquals(SubtitlePrefs(enabled = true, language = "en"), store.subtitles.first())

        store.setSubtitles(enabled = true, language = null) // a track that didn't name its language
        store.setSubtitleSize(SubtitleSize.LARGE)
        assertEquals(SubtitlePrefs(enabled = true, language = null, size = SubtitleSize.LARGE), store.subtitles.first())

        store.setSubtitles(enabled = false, language = null)
        assertEquals(SubtitlePrefs(enabled = false, size = SubtitleSize.LARGE), store.subtitles.first())
    }

    @Test
    fun audioLanguage_isRemembered() = runBlocking {
        val store = SettingsStore(RuntimeEnvironment.getApplication())
        store.setAudioLanguage("en")
        assertEquals("en", store.audioLanguage.first())
        store.setAudioLanguage("hi")
        assertEquals("hi", store.audioLanguage.first())
    }
}
