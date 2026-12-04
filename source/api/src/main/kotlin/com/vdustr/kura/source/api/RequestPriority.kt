package com.vdustr.kura.source.api

import kotlinx.coroutines.currentCoroutineContext
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

sealed class RequestPriority : AbstractCoroutineContextElement(Key) {
    abstract val isBrowsing: Boolean

    data object Browsing : RequestPriority() {
        override val isBrowsing = true
    }

    data object Background : RequestPriority() {
        override val isBrowsing = false
    }

    class WhileVisible(private val visible: () -> Boolean) : RequestPriority() {
        override val isBrowsing: Boolean get() = visible()
    }

    class Shared : RequestPriority() {
        private val callers = CopyOnWriteArrayList<RequestPriority>()
        override val isBrowsing: Boolean get() = callers.any { it.isBrowsing }

        suspend fun <T> withCaller(block: suspend () -> T): T {
            val caller = current()
            callers.add(caller)
            return try {
                block()
            } finally {
                callers.remove(caller)
            }
        }
    }

    companion object Key : CoroutineContext.Key<RequestPriority> {
        suspend fun current(): RequestPriority = currentCoroutineContext()[Key] ?: Browsing
    }
}
