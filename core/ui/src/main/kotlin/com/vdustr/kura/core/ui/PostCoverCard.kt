package com.vdustr.kura.core.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.ImageNotSupported
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.size.Precision
import com.vdustr.kura.core.model.BrowserImageRequest
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.model.RefererPolicy
import com.vdustr.kura.core.network.RefererPolicyInterceptor

private val HairlineDivider = Color(0xFF252932)
private val SkeletonSurface = Color(0xFF1C1F26)

@Composable
fun PostCoverCard(
    post: PostSummary,
    loadCover: Boolean,
    isEnriching: Boolean,
    onClick: () -> Unit,
    progress: Pair<Int, Int>? = null,
    footer: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val coverUrl = post.coverUrl
    val countHint = post.imageCountHint

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, HairlineDivider),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.75f)
                    .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                    .background(SkeletonSurface),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    loadCover && coverUrl != null -> {
                        val request = remember(coverUrl, post.coverFetchViaBrowser, post.url) {
                            val dataModel: Any = if (post.coverFetchViaBrowser) {
                                BrowserImageRequest(url = coverUrl, refererUrl = post.url)
                            } else {
                                coverUrl
                            }
                            ImageRequest.Builder(context)
                                .data(dataModel)
                                .size(540, 720)
                                .precision(Precision.INEXACT)
                                .memoryCacheKey(coverUrl)
                                .diskCacheKey(coverUrl)
                                .httpHeaders(
                                    NetworkHeaders.Builder()
                                        .set(
                                            RefererPolicyInterceptor.HEADER_SOURCE_ORIGIN,
                                            post.url,
                                        )
                                        .set(
                                            RefererPolicyInterceptor.HEADER_REFERER_POLICY,
                                            RefererPolicy.NONE.name,
                                        )
                                        .build(),
                                )
                                .build()
                        }
                        SubcomposeAsyncImage(
                            model = request,
                            contentDescription = post.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            loading = {
                                MediaPlaceholder()
                            },
                            error = {
                                Icon(
                                    imageVector = Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    countHint == 0 -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.ImageNotSupported,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "無圖片",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    isEnriching -> {
                        MediaPlaceholder()
                    }
                }
            }

            progress?.let { (done, total) ->
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { done.toFloat() / total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val accentColor = MaterialTheme.colorScheme.primary
            val textColor = MaterialTheme.colorScheme.onSurface
            val titleWithCount = remember(post.title, countHint, accentColor, textColor) {
                buildAnnotatedString {
                    if (countHint != null) {
                        withStyle(
                            SpanStyle(
                                color = accentColor,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum",
                            ),
                        ) {
                            append("[${countHint}P]")
                        }
                        append(" ")
                    }
                    withStyle(SpanStyle(color = textColor, fontWeight = FontWeight.Medium)) {
                        append(post.title)
                    }
                }
            }

            Text(
                text = titleWithCount,
                style = MaterialTheme.typography.bodyMedium,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
            )
            footer()
        }
    }
}

@Composable
fun MediaPlaceholder(modifier: Modifier = Modifier.fillMaxSize()) {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "Cover")
    val alpha by transition.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.42f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(1000),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "Loading",
    )
    Box(modifier.background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)))
}
