package com.vdustr.kura.source.api

import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.Call
import okhttp3.Response

/** Cancel blocking HTTP I/O, including the response body, when its requesting coroutine is canceled. */
suspend inline fun <T> Call.useResponse(block: (Response) -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val lifetime = Job(context[Job])
    lifetime.invokeOnCompletion { cause -> if (cause != null) cancel() }
    return try {
        execute().use(block)
    } finally {
        lifetime.complete()
    }
}
