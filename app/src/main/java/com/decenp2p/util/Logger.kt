/* DecenP2P-LAN V2.0 - markblogforpublic.github.io - Apache 2.0 */

package com.decenp2p.util

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LogEntry(
    val time: Long,
    val direction: String,
    val event: String,
    val detail: String
)

object LogManager {
    private const val MAX_LOG_ENTRIES = 500

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs

    fun log(direction: String, event: String, detail: String) {
        val entry = LogEntry(
            time = System.currentTimeMillis(),
            direction = direction,
            event = event,
            detail = detail
        )
        val current = _logs.value.toMutableList()
        current.add(entry)
        if (current.size > MAX_LOG_ENTRIES) current.removeAt(0)
        _logs.value = current
        android.util.Log.i("DecenP2P", "[$direction] $event: $detail")
    }

    fun clear() {
        _logs.value = emptyList()
    }
}

class Logger {
    fun log(direction: String, event: String, detail: String) {
        LogManager.log(direction, event, detail)
    }

    fun clear() { LogManager.clear() }
}
