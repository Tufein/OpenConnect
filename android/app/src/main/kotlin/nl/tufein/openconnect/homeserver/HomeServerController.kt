package nl.tufein.openconnect.homeserver

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.tufein.openconnect.core.Repository
import nl.tufein.openconnect.core.homeserver.AddressCheck
import nl.tufein.openconnect.core.homeserver.AddressProblem
import nl.tufein.openconnect.core.homeserver.HomeServerAddress
import nl.tufein.openconnect.core.homeserver.HomeServerHttp
import nl.tufein.openconnect.core.homeserver.HomeServerPush
import nl.tufein.openconnect.core.homeserver.PushLedger
import nl.tufein.openconnect.core.homeserver.PushOutcome
import nl.tufein.openconnect.core.homeserver.PushResult
import java.time.Instant
import java.time.LocalDate

/** Where the card keeps the server: the token encrypted, the rest plain. Tests pass a map. */
interface HomeServerSettings {
    val canStoreToken: Boolean
    var address: String?
    var token: String?
    var on: Boolean
    var ledger: String?
    var lastOkMs: Long
}

/** What the card shows. [problem] is a typed address that was refused; [last] is the last push of this session. */
data class HomeServerUi(
    val address: String = "",
    val host: String? = null,
    val hasToken: Boolean = false,
    val canStoreToken: Boolean = true,
    val on: Boolean = false,
    val busy: Boolean = false,
    val problem: AddressProblem? = null,
    val last: PushResult? = null,
    val lastAt: Instant? = null,
    val lastOk: Instant? = null,
) {
    /** The switch and the send button work only with a good address and a stored token. */
    val ready: Boolean get() = host != null && hasToken
}

sealed interface HomeServerAction {
    /** Saves the address and, when not blank, the token (a blank token keeps the one already stored). */
    data class Save(val address: String, val token: String) : HomeServerAction

    data class Switch(val on: Boolean) : HomeServerAction

    data object SendNow : HomeServerAction

    /** Forgets what was sent, so everything goes again: the server updates by id and doubles nothing. */
    data object SendAllAgain : HomeServerAction

    /** Removes the address, the token, the switch and the ledger. */
    data object Forget : HomeServerAction
}

/**
 * v1.31.0 (J3): the card *Your own server* and the push after every sync. No Android types: the network is behind
 * [HomeServerHttp], the token behind [HomeServerSettings]. One push at a time; a sync that lands while one runs is
 * picked up by the next one, because the ledger, not the moment, decides what goes.
 */
class HomeServerController(
    repo: Repository,
    http: HomeServerHttp,
    private val settings: HomeServerSettings,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val today: () -> LocalDate = { LocalDate.now() },
    private val now: () -> Instant = { Instant.now() },
) {
    private val pusher = HomeServerPush(repo, http)
    private val mutex = Mutex()
    private val _state = MutableStateFlow(snapshot())
    val state: StateFlow<HomeServerUi> = _state.asStateFlow()

    private fun snapshot(): HomeServerUi {
        val address = settings.address.orEmpty()
        val check = HomeServerAddress.check(address)
        return HomeServerUi(
            address = address,
            host = (check as? AddressCheck.Ok)?.host,
            hasToken = !settings.token.isNullOrBlank(),
            canStoreToken = settings.canStoreToken,
            on = settings.on,
            lastOk = settings.lastOkMs.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
    }

    private fun refresh() = _state.update { snapshot().copy(busy = it.busy, last = it.last, lastAt = it.lastAt, problem = it.problem) }

    fun act(action: HomeServerAction) {
        when (action) {
            is HomeServerAction.Save -> save(action.address, action.token)
            is HomeServerAction.Switch -> switch(action.on)
            HomeServerAction.SendNow -> scope.launch(io) { push(force = true) }
            HomeServerAction.SendAllAgain -> scope.launch(io) {
                mutex.withLock { settings.ledger = null }
                push(force = true)
            }
            HomeServerAction.Forget -> forget()
        }
    }

    private fun save(address: String, token: String) {
        val check = HomeServerAddress.check(address)
        if (check is AddressCheck.Bad) {
            _state.update { it.copy(problem = check.problem) }
            return
        }
        val changedServer = (check as AddressCheck.Ok).pushUrl != (HomeServerAddress.check(settings.address.orEmpty()) as? AddressCheck.Ok)?.pushUrl
        settings.address = address.trim()
        if (token.isNotBlank() && settings.canStoreToken) settings.token = token
        // Another server has had nothing yet.
        if (changedServer) settings.ledger = null
        _state.update { snapshot().copy(problem = null, last = if (changedServer) null else it.last, lastAt = if (changedServer) null else it.lastAt) }
    }

    private fun switch(on: Boolean) {
        settings.on = on && _state.value.ready
        refresh()
        if (settings.on) scope.launch(io) { push(force = false) }
    }

    private fun forget() {
        settings.on = false
        settings.address = null
        settings.token = null
        settings.ledger = null
        settings.lastOkMs = 0L
        _state.value = snapshot()
    }

    /** After a sync that wrote something: pushes only while switched on and set up. */
    fun autoPush() {
        if (settings.on && _state.value.ready) scope.launch(io) { push(force = false) }
    }

    /**
     * One push now. [force] is the *Send now* button, which works with the switch off. Returns null when it was not set
     * up, or when the switch is off and the push was automatic.
     */
    suspend fun push(force: Boolean): PushResult? = withContext(io) {
        mutex.withLock {
            val check = HomeServerAddress.check(settings.address.orEmpty()) as? AddressCheck.Ok ?: return@withLock null
            val token = settings.token?.takeIf { it.isNotBlank() } ?: return@withLock null
            if (!force && !settings.on) return@withLock null
            _state.update { it.copy(busy = true) }
            val result = try {
                pusher.run(check.pushUrl, token, PushLedger.decode(settings.ledger), today(), now())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                PushResult(PushOutcome.NETWORK, PushLedger.decode(settings.ledger))
            }
            settings.ledger = result.ledger.encode()
            if (result.outcome == PushOutcome.SENT || result.outcome == PushOutcome.NOTHING_NEW) settings.lastOkMs = now().toEpochMilli()
            _state.update { snapshot().copy(busy = false, last = result, lastAt = now(), problem = it.problem) }
            result
        }
    }
}
