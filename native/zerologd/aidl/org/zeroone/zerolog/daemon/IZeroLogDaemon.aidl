/*
 * SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
 * SPDX-License-Identifier: Apache-2.0
 */

package org.zeroone.zerolog.daemon;

/**
 * zerologd: privilege-separated, read-only kernel log (dmesg) and proc diagnostic daemon
 * for ZeroLog. Only UID 1000 (AID_SYSTEM) or UID 0 (AID_ROOT) may call it.
 */
interface IZeroLogDaemon {
    const int VERSION = 1;

    int getVersion();

    /**
     * Captures a non-destructive snapshot of the full kernel ring buffer via syslog(2)
     * SYSLOG_ACTION_READ_ALL and caches it inside zerologd for chunked reads.
     * Returns the snapshot byte length, or -1 on error.
     */
    int captureDmesgSnapshot();

    /**
     * Reads up to maxBytes starting at offset from the most recent dmesg snapshot.
     * Chunked to stay well under Binder's 1 MB transaction limit on multi-MB kernel buffers.
     */
    byte[] readDmesgChunk(int offset, int maxBytes);

    /** Releases the cached dmesg snapshot buffer to keep daemon RSS minimal. */
    void clearDmesgSnapshot();

    /**
     * Reads a strictly allowlisted kernel/system diagnostic node by key
     * ("version", "cmdline", "bootconfig", "modules", "meminfo", "vmstat",
     * "uptime", "loadavg", "interrupts", "selinux"). Returns empty string if denied/missing.
     */
    String readKernelNode(String key);
}
