package com.flymeclose.s24.shizuku

import android.os.Process
import java.io.File

/**
 * Cleans up strictly older orphan `:freeform_probe` sibling processes left behind
 * across upgrades or abnormal unbinds without risking killing the current or newer instance.
 */
object ProbeProcessGuard {
    private val whitespaceRegex = Regex("""\s+""")

    fun parseProcStatStartTimeTicks(statContent: String): Long? {
        val closeParenIdx = statContent.lastIndexOf(')')
        if (closeParenIdx < 0 || closeParenIdx + 1 >= statContent.length) {
            return null
        }
        val fields = statContent.substring(closeParenIdx + 1).trim().split(whitespaceRegex)
        // After "(comm)", field 3 (state) is index 0, so field 22 (starttime) is index 19.
        return fields.getOrNull(19)?.toLongOrNull()
    }

    fun isStaleSiblingProcess(
        candidatePid: Int,
        myPid: Int,
        candidateCmdline: String,
        expectedProcessName: String,
        candidateStartTicks: Long?,
        myStartTicks: Long?
    ): Boolean {
        if (candidatePid <= 0 || candidatePid == myPid) return false
        val normalizedCmd = candidateCmdline.substringBefore('\u0000').trim()
        if (normalizedCmd != expectedProcessName) return false
        if (candidateStartTicks == null || myStartTicks == null) return false
        return candidateStartTicks < myStartTicks
    }

    fun terminateStaleSiblings(
        myPid: Int,
        expectedProcessName: String,
        log: (String) -> Unit
    ): Int {
        return runCatching {
            val myStatFile = File("/proc/$myPid/stat")
            val myStartTicks = runCatching {
                parseProcStatStartTimeTicks(myStatFile.readText(Charsets.UTF_8))
            }.getOrNull() ?: return 0

            val procEntries = File("/proc").listFiles() ?: return 0
            var killed = 0
            for (entry in procEntries) {
                val candPid = entry.name.toIntOrNull() ?: continue
                if (candPid == myPid) continue
                val cmdline = runCatching {
                    File(entry, "cmdline").readText(Charsets.UTF_8)
                }.getOrNull() ?: continue
                val normalizedCmd = cmdline.substringBefore('\u0000').trim()
                if (normalizedCmd != expectedProcessName) continue

                val candStartTicks = runCatching {
                    parseProcStatStartTimeTicks(File(entry, "stat").readText(Charsets.UTF_8))
                }.getOrNull()
                if (isStaleSiblingProcess(
                        candidatePid = candPid,
                        myPid = myPid,
                        candidateCmdline = cmdline,
                        expectedProcessName = expectedProcessName,
                        candidateStartTicks = candStartTicks,
                        myStartTicks = myStartTicks
                    )
                ) {
                    runCatching {
                        Process.killProcess(candPid)
                        killed++
                        log("Terminated stale sibling probe pid=$candPid (startTicks=$candStartTicks < $myStartTicks)")
                    }.onFailure {
                        log("Failed to terminate stale sibling probe pid=$candPid: ${it.message}")
                    }
                }
            }
            killed
        }.onFailure {
            log("ProbeProcessGuard scan warning: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrDefault(0)
    }
}
