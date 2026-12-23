package dev.jbos.data.repo

import androidx.room.withTransaction
import dev.jbos.data.db.JbosDatabase
import dev.jbos.data.log.JbosLog
import dev.jbos.data.store.SettingsStore
import dev.jbos.domain.rules.Profile
import dev.jbos.domain.rules.Profiles
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Whose data to show: the account's catalog, and the [id] the profile's own rows are kept under. */
data class Library(val accountId: String, val id: String)

/**
 * The people watching (TODO 10). Each profile has its own favourites, channel lists, Continue
 * watching, watched episodes, recent channels and recent searches, stored under its library id
 * ([Profiles.libraryId]). The household profile keeps the plain account id, so everything saved
 * before profiles existed is the household's. The app opens on the profile used last.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileRepository(
    private val db: JbosDatabase,
    private val accounts: AccountRepository,
    private val settings: SettingsStore,
    /** Also forgets anything else kept for a deleted profile (its Trakt sign-in). */
    private val onDeleted: suspend (libraryId: String) -> Unit = {},
) {
    private val accountId: Flow<String?> = accounts.credentials.map { it?.accountId }.distinctUntilChanged()

    /** Household first, then the others in the order they were added. */
    val profiles: Flow<List<Profile>> = accountId.flatMapLatest { id ->
        if (id == null) flowOf(listOf(Profile.HOUSEHOLD)) else settings.profiles(id)
    }

    /** The profile in use; Household if the saved one has been deleted. */
    val active: Flow<Profile> = accountId.flatMapLatest { id ->
        if (id == null) flowOf(Profile.HOUSEHOLD)
        else combine(settings.profiles(id), settings.activeProfileId(id)) { list, active ->
            list.firstOrNull { it.id == active } ?: Profile.HOUSEHOLD
        }
    }.distinctUntilChanged()

    /** The current account and profile, or null before an account is set up. */
    val library: Flow<Library?> = accountId.flatMapLatest { id ->
        if (id == null) flowOf(null)
        else combine(settings.profiles(id), settings.activeProfileId(id)) { list, active ->
            val profileId = list.firstOrNull { it.id == active }?.id ?: Profile.HOUSEHOLD_ID
            Library(id, Profiles.libraryId(id, profileId))
        }
    }.distinctUntilChanged()

    suspend fun currentLibrary(): Library = library.first() ?: accounts.currentCredentials().accountId.let { Library(it, it) }

    suspend fun switchTo(profileId: Long) {
        val id = accounts.currentCredentials().accountId
        settings.setActiveProfile(id, profileId)
        JbosLog.i(TAG, "Switched to profile $profileId")
    }

    /** Adds a profile; returns it, or null if the name is blank or there are already [Profiles.MAX_PROFILES]. */
    suspend fun add(name: String): Profile? {
        val id = accounts.currentCredentials().accountId
        var added: Profile? = null
        settings.updateProfiles(id) { list -> Profiles.add(list, name)?.also { added = it.last() } ?: list }
        added?.let { JbosLog.i(TAG, "Added profile ${it.id}") }
        return added
    }

    suspend fun rename(profileId: Long, name: String) {
        val clean = Profiles.cleanName(name) ?: return
        if (profileId == Profile.HOUSEHOLD_ID) return
        settings.updateProfiles(accounts.currentCredentials().accountId) { list ->
            list.map { if (it.id == profileId) it.copy(name = clean) else it }
        }
    }

    /** Moves [profileId] on to the next colour, from the one saved (two quick presses: two steps). */
    suspend fun nextColor(profileId: Long) {
        settings.updateProfiles(accounts.currentCredentials().accountId) { list ->
            list.map { if (it.id == profileId) it.copy(colorIndex = (it.colorIndex + 1).mod(Profiles.COLORS)) else it }
        }
    }

    suspend fun setColor(profileId: Long, colorIndex: Int) {
        settings.updateProfiles(accounts.currentCredentials().accountId) { list ->
            list.map { if (it.id == profileId) it.copy(colorIndex = colorIndex.mod(Profiles.COLORS)) else it }
        }
    }

    /** Deletes a profile and everything it saved. The household can't be deleted. */
    suspend fun delete(profileId: Long) {
        if (profileId == Profile.HOUSEHOLD_ID) return
        val id = accounts.currentCredentials().accountId
        if (settings.activeProfileId(id).first() == profileId) settings.setActiveProfile(id, Profile.HOUSEHOLD_ID)
        val libraryId = Profiles.libraryId(id, profileId)
        val dao = db.profileDao()
        db.withTransaction {
            dao.deleteFavorites(libraryId)
            dao.deletePositions(libraryId)
            dao.deleteSeriesProgress(libraryId)
            dao.deleteWatched(libraryId)
            dao.deleteWatchedMovies(libraryId)
            dao.deleteListItems(libraryId)
            dao.deleteLists(libraryId)
        }
        settings.forgetLibrary(libraryId)
        // Off the list last: if clearing its data fails, the profile is still there to delete again,
        // rather than its data waiting for the next new profile (ids are reused).
        settings.updateProfiles(id) { list -> list.filterNot { it.id == profileId } }
        onDeleted(libraryId)
        JbosLog.i(TAG, "Deleted profile $profileId")
    }

    private companion object {
        const val TAG = "Profiles"
    }
}
