package com.flymeclose.s24.shizuku

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogRingBuffer(private val capacity: Int = 80) {
    private val deque = ArrayDeque<String>(capacity)
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Volatile
    var onAppend: ((String) -> Unit)? = null

    fun append(tag: String, message: String) {
        val line = synchronized(this) {
            val ts = timeFormat.format(Date())
            val formatted = "$ts [$tag] $message"
            if (deque.size >= capacity) {
                deque.removeFirst()
            }
            deque.addLast(formatted)
            formatted
        }
        onAppend?.invoke(line)
    }

    fun snapshot(): List<String> = synchronized(this) {
        deque.toList()
    }

    fun clear() = synchronized(this) {
        deque.clear()
    }
}
