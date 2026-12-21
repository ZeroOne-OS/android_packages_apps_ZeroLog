/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.data

import android.os.ServiceManager
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import org.zeroone.zerolog.daemon.IZeroLogDaemon

/**
 * Thin Binder client for the privilege-separated read-only zerologd daemon.
 * Never throws: if zerologd is unavailable, callers transparently fall back to logcat -b kernel
 * or direct procfs reads.
 */
object ZeroLogDaemonClient {
    private const val TAG = "ZeroLogDaemonClient"
    private const val SERVICE_NAME = "zerologd"
    private const val CHUNK_SIZE = 256 * 1024

    @Volatile
    private var cached: IZeroLogDaemon? = null

    private fun getService(): IZeroLogDaemon? {
        val existing = cached
        if (existing != null && existing.asBinder().isBinderAlive) {
            return existing
        }
        return runCatching {
            val binder = ServiceManager.getService(SERVICE_NAME) ?: return null
            IZeroLogDaemon.Stub.asInterface(binder).also { cached = it }
        }.onFailure {
            Log.w(TAG, "Unable to reach $SERVICE_NAME", it)
        }.getOrNull()
    }

    fun isAvailable(): Boolean = runCatching {
        val svc = getService() ?: return false
        svc.version >= 1
    }.getOrDefault(false)

    /**
     * Reads the full boot-to-now kernel ring buffer via zerologd chunked snapshots.
     * Returns null if zerologd is unreachable or syslog(READ_ALL) failed.
     */
    fun readDmesgFull(): String? {
        val svc = getService() ?: return null
        return runCatching {
            val totalLen = svc.captureDmesgSnapshot()
            if (totalLen < 0) return null
            try {
                if (totalLen == 0) return ""
                val out = ByteArrayOutputStream(totalLen.coerceAtMost(4 * 1024 * 1024))
                var offset = 0
                while (offset < totalLen) {
                    val chunk = svc.readDmesgChunk(offset, CHUNK_SIZE)
                    if (chunk == null || chunk.isEmpty()) break
                    out.write(chunk)
                    offset += chunk.size
                }
                out.toString(Charsets.UTF_8.name())
            } finally {
                runCatching { svc.clearDmesgSnapshot() }
            }
        }.onFailure {
            Log.w(TAG, "readDmesgFull failed", it)
            cached = null
        }.getOrNull()
    }

    fun readKernelNode(key: String): String {
        val svc = getService()
        if (svc != null) {
            val fromDaemon = runCatching { svc.readKernelNode(key) }.getOrNull()
            if (!fromDaemon.isNullOrEmpty()) return fromDaemon
        }
        val fallbackPath = when (key) {
            "version" -> "/proc/version"
            "cmdline" -> "/proc/cmdline"
            "bootconfig" -> "/proc/bootconfig"
            "modules" -> "/proc/modules"
            "meminfo" -> "/proc/meminfo"
            "vmstat" -> "/proc/vmstat"
            "uptime" -> "/proc/uptime"
            "loadavg" -> "/proc/loadavg"
            "interrupts" -> "/proc/interrupts"
            "selinux" -> "/sys/fs/selinux/enforce"
            else -> return ""
        }
        return runCatching {
            val file = File(fallbackPath)
            if (file.canRead()) file.readText() else ""
        }.getOrDefault("")
    }
}
