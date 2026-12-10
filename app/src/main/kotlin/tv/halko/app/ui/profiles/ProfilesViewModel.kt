// Copyright (C) 2026 OdinHex and the Halko contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms apply under section 7 of the licence: see ADDITIONAL-TERMS.txt

package tv.halko.app.ui.profiles

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import tv.halko.app.AppContainer
import tv.halko.app.core.model.Profile
import tv.halko.app.core.model.SourceId
import tv.halko.app.provider.ProviderException
import tv.halko.app.provider.RemoteProfile

class ProfilesViewModel(private val container: AppContainer) : ViewModel() {
    private val manager = container.profileManager

    val profiles: StateFlow<List<Profile>> = manager.profiles
    val active: StateFlow<String> = manager.active
    val chosen: StateFlow<Boolean> = manager.chosen
    val loaded: StateFlow<Boolean> = manager.loaded

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Switches profile after checking its PIN. Returns false (and sets [error]) on a wrong PIN. */
    fun choose(profile: Profile, pin: String?, onDone: () -> Unit = {}) {
        if (!manager.checkPin(profile, pin.orEmpty())) {
            _error.value = "That PIN isn't right."
            return
        }
        _error.value = null
        // The switch changes app-wide state in steps, so it runs app-wide: leaving this screen mustn't stop it half done.
        val switch = container.appScope.async { container.switchProfile(profile.id) }
        viewModelScope.launch {
            when (switch.awaitOrNull(::logFailure)) {
                true -> onDone()
                false -> _error.value = "That profile was removed. Choose another."
                null -> _error.value = "Couldn't switch to that profile. Try again."
            }
        }
    }

    /** An icon for a profile not made yet, unlike the others'; the add screen starts from it. */
    fun suggestedIcon(): tv.halko.app.data.profiles.ProfileIcon =
        tv.halko.app.data.profiles.ProfileIcon.generate(java.util.UUID.randomUUID().toString(), manager.takenIcons())

    fun setIcon(profile: Profile, icon: tv.halko.app.data.profiles.ProfileIcon) {
        viewModelScope.launch { manager.setIcon(profile.id, icon) }
    }

    fun create(name: String, isKids: Boolean, pin: String?, icon: tv.halko.app.data.profiles.ProfileIcon? = null, onDone: () -> Unit) {
        if (pin != null && pin.isNotEmpty() && (pin.length != 4 || !pin.all { it.isDigit() })) {
            _error.value = "A PIN is four digits."
            return
        }
        _error.value = null
        viewModelScope.launch {
            manager.create(name, isKids, pin, icon)
            onDone()
        }
    }

    /**
     * Removes a profile, with its servers, sync sign-ins and favourites, after checking its PIN. A wrong PIN sets
     * [error] and leaves it; [onDone] runs once it's gone.
     */
    fun remove(profile: Profile, pin: String?, onDone: () -> Unit = {}) {
        _error.value = null
        // Signing out of its servers runs app-wide: leaving this screen mustn't stop it half done.
        val removal = container.appScope.async { container.profileRemoval.remove(profile.id, pin) }
        viewModelScope.launch {
            when (removal.awaitOrNull(::logFailure)) {
                tv.halko.app.data.ProfileRemoval.Outcome.REMOVED -> onDone()
                tv.halko.app.data.ProfileRemoval.Outcome.WRONG_PIN -> _error.value = "That PIN isn't right."
                tv.halko.app.data.ProfileRemoval.Outcome.NOT_ALLOWED -> _error.value = "The profile in use can't be removed."
                null -> _error.value = "Couldn't remove that profile. Try again."
            }
        }
    }

    fun clearError() {
        _error.value = null
    }

    // Addresses and keys are taken out, as in a crash report.
    private fun logFailure(e: Throwable) {
        runCatching { android.util.Log.w("Halko", tv.halko.app.data.diagnostics.CrashScrubber.scrub(android.util.Log.getStackTraceString(e))) }
    }
}

/**
 * Waits for work started in the app's scope; null when it failed, after [report]. The app scope's handler never sees a
 * failure kept in a [Deferred], and rethrowing it here would crash the screen waiting for it. Cancellation still cancels.
 */
internal suspend fun <T> Deferred<T>.awaitOrNull(report: (Throwable) -> Unit): T? = try {
    await()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    report(e)
    null
}

sealed interface RemoteProfilesState {
    data object Loading : RemoteProfilesState
    data class Loaded(val profiles: List<RemoteProfile>) : RemoteProfilesState
    data class Failed(val message: String) : RemoteProfilesState
}

/** Lists a server's users/profiles (Plex Home, Silo household) and switches to one. */
class ServerUsersViewModel(private val container: AppContainer, private val source: SourceId) : ViewModel() {
    private val _state = MutableStateFlow<RemoteProfilesState>(RemoteProfilesState.Loading)
    val state: StateFlow<RemoteProfilesState> = _state.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private val _switching = MutableStateFlow(false)
    val switching: StateFlow<Boolean> = _switching.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                val list = container.sourceManager.remoteProfiles(source)
                if (list.isEmpty()) RemoteProfilesState.Failed("This server has no other users or profiles.") else RemoteProfilesState.Loaded(list)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RemoteProfilesState.Failed(e.message ?: "Couldn't load users.")
            }
        }
    }

    fun switchTo(profile: RemoteProfile, pin: String?, onDone: () -> Unit) {
        if (_switching.value) return
        _switching.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                container.sourceManager.switchRemoteProfile(source, profile.id, pin)
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _error.value = e.message
            } catch (e: Exception) {
                _error.value = "Couldn't switch user. Check the server is online."
            } finally {
                _switching.value = false
            }
        }
    }
}
