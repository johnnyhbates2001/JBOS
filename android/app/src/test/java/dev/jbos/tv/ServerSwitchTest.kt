package dev.jbos.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.jbos.data.store.CredentialStore
import dev.jbos.tv.di.AppContainer
import dev.jbos.tv.ui.common.EntryFocus
import dev.jbos.tv.ui.common.LocalAppContainer
import dev.jbos.tv.ui.settings.SettingsScreen
import dev.jbos.tv.ui.theme.JbosTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The provider's other server URLs for the same login (TODO 23). All addresses are fake. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class ServerSwitchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var container: AppContainer
    private val mirror = "http://mirror.invalid"

    @Before fun setUp() {
        container = seededContainer()
        runBlocking { container.credentialStore.save(TEST_CREDS, listOf(TEST_CREDS.serverUrl, mirror)) }
    }

    @After fun tearDown() { compose.closeDatabase(container) }

    @Test fun theOldSavedFormStillReads() {
        val saved = CredentialStore.decodeJson("""{"server":"http://old.invalid","username":"Demo","password":"pw"}""")!!
        assertEquals("old.invalid:80/demo", saved.credentials.accountId)
        assertEquals(listOf("http://old.invalid"), saved.servers)
    }

    @Test fun switchingKeepsTheAccountAndItsCatalog() = runBlocking {
        val accounts = container.accountRepository
        assertEquals(mirror, accounts.nextServer())
        accounts.useServer(mirror)

        val creds = accounts.currentCredentials()
        assertEquals(mirror, creds.serverUrl)
        assertEquals("the id, and so all saved data, stays", TEST_CREDS.accountId, creds.accountId)
        assertEquals(12, container.catalogRepository.channels("1").first().size)
        assertTrue(container.catalogRepository.liveStreamUrl(1001).startsWith(mirror))
        // And back again, wrapping round the list.
        assertEquals(TEST_CREDS.serverUrl, accounts.nextServer())
    }

    @Test fun theServerInUseCantBeRemoved() = runBlocking {
        val accounts = container.accountRepository
        accounts.removeServer(TEST_CREDS.serverUrl)
        assertEquals(listOf(TEST_CREDS.serverUrl, mirror), accounts.servers.first())
        accounts.removeServer(mirror)
        assertEquals(listOf(TEST_CREDS.serverUrl), accounts.servers.first())
        assertNull(accounts.nextServer())
    }

    @Test fun settingsListsTheServers() {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                JbosTheme { SettingsScreen(EntryFocus(), onChangeAccount = {}, onResync = {}, onManageCategories = {}, onSignedOut = {}) }
            }
        }
        compose.awaitText(TEST_CREDS.serverUrl + "  ·  in use")
        compose.awaitText(mirror)
        compose.awaitText("Use this one")
        compose.awaitText("Test all")
    }
}
