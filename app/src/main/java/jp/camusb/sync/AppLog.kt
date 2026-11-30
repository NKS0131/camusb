package jp.camusb.sync

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    const val TAG = "CamUSB"
    val lines = MutableStateFlow<List<String>>(emptyList())
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun i(msg: String) {
        Log.i(TAG, msg)
        add(msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        Log.e(TAG, msg, t)
        add("ERR $msg" + (t?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""))
    }

    private fun add(msg: String) {
        val line = "${fmt.format(Date())} $msg"
        lines.value = (listOf(line) + lines.value).take(100)
    }
}
