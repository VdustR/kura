package com.vdustr.kura

import coil3.disk.DiskCache
import okio.FileSystem
import okio.Path
import java.util.concurrent.locks.StampedLock

/** Keeps Coil's journal and LRU order while replacing its immutable size limit. */
internal class AdjustableImageCache(override val directory: Path, initialLimit: Long) : DiskCache {
    override val fileSystem = FileSystem.SYSTEM
    private val lock = StampedLock()
    private fun open(limit: Long) =
        DiskCache.Builder().directory(directory).fileSystem(fileSystem).maxSizeBytes(limit).build()

    @Volatile private var cache = open(initialLimit)
    override val maxSize get() = cache.maxSize
    override val size get() = read { cache.size }

    // Called on the serial settings worker. Snapshots may be closed on another thread.
    fun enforceLimit(limit: Long) {
        val stamp = lock.writeLock()
        try {
            if (cache.maxSize != limit) {
                cache.shutdown()
                cache = open(limit)
            }
            if (cache.size > limit) {
                // Closing an initialized Coil cache trims it, even if no subsequent write occurs.
                cache.shutdown()
                cache = open(limit)
            }
        } finally {
            lock.unlockWrite(stamp)
        }
    }

    private inline fun <T> read(action: () -> T): T {
        val stamp = lock.readLock()
        return try {
            action()
        } finally {
            lock.unlockRead(stamp)
        }
    }

    private inner class Lease(val stamp: Long) {
        private var closed = false

        @Synchronized fun release() {
            if (!closed) {
                closed = true
                lock.unlockRead(stamp)
            }
        }

        fun snapshot(entry: DiskCache.Snapshot): DiskCache.Snapshot = object : DiskCache.Snapshot by entry {
            override fun close() = try {
                entry.close()
            } finally {
                release()
            }
            override fun closeAndOpenEditor() = transfer { entry.closeAndOpenEditor()?.let(::editor) }
        }

        fun editor(entry: DiskCache.Editor): DiskCache.Editor = object : DiskCache.Editor by entry {
            override fun abort() = try {
                entry.abort()
            } finally {
                release()
            }
            override fun commit() = try {
                entry.commit()
            } finally {
                release()
            }
            override fun commitAndOpenSnapshot() = transfer { entry.commitAndOpenSnapshot()?.let(::snapshot) }
        }

        inline fun <T> transfer(block: () -> T?): T? {
            var transferred = false
            return try {
                block().also { transferred = it != null }
            } finally {
                if (!transferred) release()
            }
        }
    }

    override fun openSnapshot(key: String): DiskCache.Snapshot? {
        val stamp = lock.tryReadLock()
        if (stamp == 0L) return null
        val lease = Lease(stamp)
        return lease.transfer { cache.openSnapshot(key)?.let(lease::snapshot) }
    }

    override fun openEditor(key: String): DiskCache.Editor? {
        val stamp = lock.tryReadLock()
        if (stamp == 0L) return null
        val lease = Lease(stamp)
        return lease.transfer { cache.openEditor(key)?.let(lease::editor) }
    }

    override fun remove(key: String) = read { cache.remove(key) }
    override fun clear() = read { cache.clear() }
    override fun shutdown() {
        val stamp = lock.writeLock()
        try {
            cache.shutdown()
        } finally {
            lock.unlockWrite(stamp)
        }
    }
}
