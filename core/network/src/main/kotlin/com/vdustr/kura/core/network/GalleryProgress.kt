package com.vdustr.kura.core.network

/** Accumulate resolved article sources while the client renders the post in batches. */
internal class GalleryProgress {
    private val seen = linkedSetOf<String>()
    private var quietRounds = 0
    val urls get() = seen.toList()

    fun observe(images: List<String>, bodyReady: Boolean): Boolean {
        quietRounds = if (seen.addAll(images) || !bodyReady || images.isEmpty()) 0 else quietRounds + 1
        return quietRounds >= 6
    }
}
