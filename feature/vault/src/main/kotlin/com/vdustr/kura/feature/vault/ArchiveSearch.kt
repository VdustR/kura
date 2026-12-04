package com.vdustr.kura.feature.vault

import com.vdustr.kura.core.database.DownloadStatus
import com.vdustr.kura.core.database.DownloadTaskEntity
import java.text.Normalizer

internal fun initialCompletedTab(tasks: List<DownloadTaskEntity>, lastCompleted: Boolean): Boolean =
    (tasks.isNotEmpty() && tasks.all { it.status == DownloadStatus.COMPLETED.name }) || lastCompleted

internal fun drawArchive(candidates: List<DownloadTaskEntity>, previousKey: String? = null): DownloadTaskEntity? =
    candidates.filterNot { it.postKey == previousKey }.randomOrNull()

internal fun filterArchive(
    tasks: List<DownloadTaskEntity>,
    query: String,
    source: String?,
    completed: Boolean,
): List<DownloadTaskEntity> {
    val candidates = tasks.filter {
        (it.status == DownloadStatus.COMPLETED.name) == completed &&
            (source == null || it.siteId == source)
    }
    val needle = normalize(query)
    if (needle.isEmpty()) return candidates
    return candidates.mapNotNull { task ->
        val title = normalize(task.title)
        var best = 0.0
        for (start in title.indices.filter { title[it] == needle.first() }) {
            var pos = start
            var matched = 0
            for (char in needle) {
                val next = title.indexOf(char, pos)
                if (next < 0) break
                pos = next + 1
                matched++
            }
            if (matched ==
                needle.length
            ) {
                best =
                    maxOf(best, needle.length.toDouble() / (pos - start) + needle.length.toDouble() / title.length)
            }
        }
        if (best > 0) task to best else null
    }.sortedWith(
        compareByDescending<Pair<DownloadTaskEntity, Double>> {
            it.second
        }.thenBy { it.first.title }.thenBy { it.first.postKey },
    ).map { it.first }
}

private fun normalize(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().filterNot {
    it.isWhitespace()
}
