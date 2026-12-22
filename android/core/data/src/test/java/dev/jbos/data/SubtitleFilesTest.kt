package dev.jbos.data

import dev.jbos.data.repo.SubtitleRepository
import dev.jbos.data.repo.SubtitleResult
import dev.jbos.data.repo.SubtitleTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Downloaded subtitles: one file per item and language, and the viewer's timing kept beside it. */
class SubtitleFilesTest {
    private val dir: File = Files.createTempDirectory("subs").toFile()
    private val repo = SubtitleRepository(dir, client = null, store = null, tmdbIdOf = { null }, showImdbIdOf = { _, _ -> null })
    private val film = SubtitleTarget(episode = false, id = 12, title = "A Made-Up Film (2020)")

    @Test fun filesAreKeptPerLanguage_englishUnderItsFirstName() = runBlocking {
        File(dir, "m12.srt").writeText("x")
        File(dir, "m12.fr.srt").writeText("y")
        assertEquals("m12.srt", repo.cached(film)?.name)
        assertEquals("m12.fr.srt", repo.cached(film, "fr")?.name)
        assertNull(repo.cached(film, "pt-BR"))
        assertTrue(repo.fetch(film, null, "fr") is SubtitleResult.Found)
        // Without OpenSubtitles (no key), nothing new is looked for.
        assertEquals(SubtitleResult.NotFound, repo.fetch(film, null, "de"))
    }

    @Test fun timing_isRemembered_andForgottenAtZero() {
        val file = File(dir, "m12.srt").apply { writeText("x") }
        assertEquals(0L, repo.offsetOf(file))
        repo.setOffset(file, -750)
        assertEquals(-750L, repo.offsetOf(file))
        repo.setOffset(file, 0)
        assertEquals(0L, repo.offsetOf(file))
        assertTrue(!File(file.path + ".offset").exists())
    }
}
