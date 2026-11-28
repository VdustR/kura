package com.vdustr.kura

import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class AdjustableImageCacheTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun trimsOldestAfterActiveWriteAndResumesAfterRestart() {
        val dir = temp.newFolder().toOkioPath()
        val cache = AdjustableImageCache(dir, 1024)
        fun write(key: String) {
            val editor = checkNotNull(cache.openEditor(key))
            cache.fileSystem.write(editor.data) { write(ByteArray(96)) }
            editor.commit()
        }
        write("first")
        write("old")
        cache.openSnapshot("first")!!.close()
        val pending = cache.openEditor("new")!!
        cache.fileSystem.write(pending.data) { write(ByteArray(96)) }
        val trim = CompletableFuture.runAsync { cache.enforceLimit(200) }
        pending.commitAndOpenSnapshot()!!.close()
        trim.get(5, TimeUnit.SECONDS)
        assertTrue(cache.size <= 200)
        assertNull(cache.openSnapshot("old"))
        assertNotNull(cache.openSnapshot("first")?.also { it.close() })
        cache.shutdown()

        val reopened = AdjustableImageCache(dir, 100)
        reopened.enforceLimit(100)
        assertTrue(reopened.size <= 100)
        assertNotNull(reopened.openSnapshot("first")?.also { it.close() })
        reopened.shutdown()
    }
}
