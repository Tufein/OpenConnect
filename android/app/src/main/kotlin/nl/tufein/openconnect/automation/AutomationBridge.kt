package nl.tufein.openconnect.automation

import android.content.Context
import android.content.Intent
import nl.tufein.openconnect.core.AutomationSummary

/** Hands the summary to other apps. The app broadcasts it; tests pass a fake that keeps what it got. */
fun interface AutomationSender {
    fun send(extras: Map<String, Any>)
}

/**
 * v1.30.0 (K3): the summary as an implicit broadcast with the action [AutomationSummary.ACTION]. Tasker ("Intent
 * Received") and Home Assistant's companion app (the "Last update trigger" sensor) register for it while they run.
 * Nothing comes back: this app has no receiver for it.
 */
class AndroidAutomationSender(private val context: Context) : AutomationSender {
    override fun send(extras: Map<String, Any>) {
        val intent = Intent(AutomationSummary.ACTION)
        for ((key, value) in extras) {
            when (value) {
                is Int -> intent.putExtra(key, value)
                is Long -> intent.putExtra(key, value)
                is Double -> intent.putExtra(key, value)
                is Boolean -> intent.putExtra(key, value)
                else -> intent.putExtra(key, value.toString())
            }
        }
        context.sendBroadcast(intent)
    }
}

/**
 * Sends the summary only while the switch is on, and only when it differs from the last one sent, so an automation
 * that fires on every broadcast fires on a change and not on every screen that reloads.
 */
class AutomationBridge(private val sender: AutomationSender, private val enabled: () -> Boolean) {
    private var last: Map<String, Any>? = null

    val isOn: Boolean get() = enabled()

    /** True when it was sent. */
    @Synchronized
    fun publish(summary: Map<String, Any>): Boolean {
        if (!enabled()) {
            last = null
            return false
        }
        if (summary == last) return false
        sender.send(summary)
        last = summary
        return true
    }

    /** Forgets what was sent, so switching on sends the current summary at once. */
    @Synchronized
    fun reset() {
        last = null
    }
}
