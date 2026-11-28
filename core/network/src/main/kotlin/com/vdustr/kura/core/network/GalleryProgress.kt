package com.vdustr.kura.core.network

/** Accumulate resolved article sources while the client renders the post in batches. */
internal class GalleryProgress(private val expected: Int) {
    private val seen = linkedSetOf<String>()
    private var quietRounds = 0
    val urls get() = seen.toList()

    fun observe(images: List<String>): Boolean {
        quietRounds = if (seen.addAll(images)) 0 else quietRounds + 1
        return seen.isNotEmpty() && ((expected > 0 && seen.size >= expected) || quietRounds >= 6)
    }
}
