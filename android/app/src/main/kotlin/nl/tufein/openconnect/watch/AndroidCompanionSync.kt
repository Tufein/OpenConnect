package nl.tufein.openconnect.watch

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.companion.ObservingDevicePresenceRequest
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi

/**
 * B3 (v2.4.0): the real [CompanionSync], on Android's CompanionDeviceManager.
 *
 * Turning the switch on asks Android once, with its own window, to associate the remembered watch; after that the system
 * starts [GarminCompanionService] when the watch comes near. Turning it off, forgetting the watch or replacing it drops
 * the association. The association is local: the app never scans, pairs or sends anything over a network here.
 *
 * Presence callbacks exist from Android 12 (API 31). The modern association callback needs Android 13 (API 33); on 12 and
 * 12L the old device chooser is used. Below Android 12 the app passes [NoCompanionSync] instead and keeps only the
 * periodic WorkManager job.
 */
@RequiresApi(31)
class AndroidCompanionSync(private val context: Context) : CompanionSync {
    override val presence: Boolean get() = true

    private val handler by lazy { Handler(Looper.getMainLooper()) }

    override fun set(enabled: Boolean, watch: GarminBleWatch?) {
        val manager = manager() ?: return
        if (!enabled) {
            watch?.let { forget(manager, it.address) }
            return
        }
        val address = watch?.address ?: return
        if (associated(manager, address)) observe(manager, address) else associate(manager, address)
    }

    override fun resume(watch: GarminBleWatch?) {
        val address = watch?.address ?: return
        val manager = manager() ?: return
        if (associated(manager, address)) observe(manager, address)
    }

    override fun forget(address: String?) {
        if (address == null) return
        val manager = manager() ?: return
        forget(manager, address)
    }

    /** The system service can be absent on a phone without the companion-device feature; then there is nothing to ask. */
    private fun manager(): CompanionDeviceManager? = runCatching {
        context.getSystemService(CompanionDeviceManager::class.java)
    }.getOrNull()

    private fun associated(manager: CompanionDeviceManager, address: String): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 33) Modern.associated(manager, address) else Old.associated(manager, address)
    }.getOrDefault(false)

    private fun observe(manager: CompanionDeviceManager, address: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 36) Newest.observe(manager, address) else Old.observe(manager, address)
        }
    }

    private fun forget(manager: CompanionDeviceManager, address: String) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) Modern.disassociate(manager, address) else Old.disassociate(manager, address)
        }
    }

    private fun associate(manager: CompanionDeviceManager, address: String) {
        val request = runCatching {
            AssociationRequest.Builder()
                .setSingleDevice(true)
                .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
                .build()
        }.getOrNull() ?: return
        runCatching {
            val then: (String) -> Unit = { near -> observeBound(near) }
            if (Build.VERSION.SDK_INT >= 33) {
                Modern.associate(manager, request, address, handler, then)
            } else {
                Old.associate(context, manager, request, address, handler, then)
            }
        }
    }

    private fun observeBound(address: String) {
        val manager = manager() ?: return
        observe(manager, address)
    }

    /** API 31 and 32: presence exists, but the association uses the old device chooser and has no AssociationInfo yet. */
    @RequiresApi(31)
    private object Old {
        @Suppress("DEPRECATION")
        fun associated(manager: CompanionDeviceManager, address: String): Boolean =
            manager.getAssociations().any { it.equals(address, ignoreCase = true) }

        @Suppress("DEPRECATION")
        fun observe(manager: CompanionDeviceManager, address: String) = manager.startObservingDevicePresence(address)

        @Suppress("DEPRECATION")
        fun disassociate(manager: CompanionDeviceManager, address: String) = manager.disassociate(address)

        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        fun associate(
            context: Context,
            manager: CompanionDeviceManager,
            request: AssociationRequest,
            address: String,
            handler: Handler,
            observe: (String) -> Unit,
        ) {
            manager.associate(
                request,
                object : CompanionDeviceManager.Callback() {
                    override fun onDeviceFound(intentSender: IntentSender) {
                        runCatching {
                            // The system chooser is its own screen; from an application context it needs its own task.
                            context.startIntentSender(
                                intentSender,
                                null,
                                Intent.FLAG_ACTIVITY_NEW_TASK,
                                Intent.FLAG_ACTIVITY_NEW_TASK,
                                0,
                            )
                        }
                        // The association is made when the person confirms; start observing once it is there.
                        observeWhenAssociated(manager, address, handler, observe, ATTEMPTS)
                    }

                    override fun onFailure(error: CharSequence?) = Unit
                },
                handler,
            )
        }

        private const val ATTEMPTS = 6

        private fun observeWhenAssociated(
            manager: CompanionDeviceManager,
            address: String,
            handler: Handler,
            observe: (String) -> Unit,
            attempts: Int,
        ) {
            if (attempts <= 0) return
            handler.postDelayed({
                if (associated(manager, address)) observe(address)
                else observeWhenAssociated(manager, address, handler, observe, attempts - 1)
            }, 5_000L)
        }
    }

    /** API 33 and newer: the system reports the association itself, with an id that newer presence calls need. */
    @RequiresApi(33)
    private object Modern {
        fun associated(manager: CompanionDeviceManager, address: String): Boolean =
            manager.myAssociations.any { it.matches(address) }

        fun disassociate(manager: CompanionDeviceManager, address: String) {
            val id = manager.myAssociations.firstOrNull { it.matches(address) }?.id ?: return
            manager.disassociate(id)
        }

        fun associate(
            manager: CompanionDeviceManager,
            request: AssociationRequest,
            address: String,
            handler: Handler,
            observe: (String) -> Unit,
        ) {
            manager.associate(
                request,
                object : CompanionDeviceManager.Callback() {
                    override fun onAssociationCreated(associationInfo: AssociationInfo) = observe(address)

                    override fun onFailure(error: CharSequence?) = Unit
                },
                handler,
            )
        }

        fun AssociationInfo.matches(address: String): Boolean =
            deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
    }

    /** API 36 and newer: presence is observed by association id, and the old MAC-address call is deprecated. */
    @RequiresApi(36)
    private object Newest {
        fun observe(manager: CompanionDeviceManager, address: String) {
            val id = manager.myAssociations.firstOrNull {
                it.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true
            }?.id ?: return
            manager.startObservingDevicePresence(
                ObservingDevicePresenceRequest.Builder().setAssociationId(id).build(),
            )
        }
    }
}
