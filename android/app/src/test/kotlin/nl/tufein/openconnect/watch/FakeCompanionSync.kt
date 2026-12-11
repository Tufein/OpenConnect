package nl.tufein.openconnect.watch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** B3 (v2.4.0): a CompanionDeviceManager that records what the controller asked, without an Android association. */
class FakeCompanionSync(override val presence: Boolean = true) : CompanionSync {
    /** Every switch change, as the address of the watch it was for (null when there was none). */
    val sets = ArrayList<Pair<Boolean, String?>>()

    /** Every start that only picked up an existing association. */
    val resumed = ArrayList<String?>()

    /** Every *Link again* ask (v2.4.1), as the address of the watch it was for. */
    val reassociated = ArrayList<String?>()

    /** Every address whose association was dropped. */
    val forgotten = ArrayList<String?>()

    private val _state = MutableStateFlow<CompanionState>(
        if (presence) CompanionState.NotAssociated else CompanionState.Unsupported,
    )
    override val state: StateFlow<CompanionState> = _state.asStateFlow()

    /** The last switch change, or null when the controller never asked. */
    val last: Pair<Boolean, String?>? get() = sets.lastOrNull()

    /** v2.4.1: what Android answered last; tests put the standing here on purpose. */
    fun standing(standing: CompanionState) {
        _state.value = standing
    }

    /** v2.4.1: Android refused, with its own words, like the real callbacks now report. */
    fun fail(detail: String?) {
        _state.value = CompanionState.Failed(detail)
    }

    override fun set(enabled: Boolean, watch: GarminBleWatch?) {
        sets += enabled to watch?.address
        _state.value = when {
            !presence -> CompanionState.Unsupported
            !enabled || watch == null -> CompanionState.NotAssociated
            _state.value is CompanionState.Associated -> CompanionState.Associated
            else -> CompanionState.Pairing
        }
    }

    override fun resume(watch: GarminBleWatch?) {
        resumed += watch?.address
        if (presence && watch != null && _state.value !is CompanionState.Associated) {
            _state.value = CompanionState.NotAssociated
        }
    }

    override fun reassociate(watch: GarminBleWatch?) {
        reassociated += watch?.address
        if (presence && watch != null) {
            _state.value = if (_state.value is CompanionState.Associated) {
                CompanionState.Associated
            } else {
                CompanionState.Pairing
            }
        }
    }

    override fun forget(address: String?) {
        forgotten += address
        if (presence) _state.value = CompanionState.NotAssociated
    }
}
