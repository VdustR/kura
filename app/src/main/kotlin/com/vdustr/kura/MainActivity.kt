package com.vdustr.kura

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vdustr.kura.core.model.PostSummary
import com.vdustr.kura.core.network.WebViewVerificationContract
import com.vdustr.kura.core.network.WebViewVerificationRequest
import com.vdustr.kura.feature.feed.FeedScreen
import com.vdustr.kura.feature.feed.FeedViewModel
import com.vdustr.kura.feature.reader.ReaderScreen
import com.vdustr.kura.feature.reader.ReaderViewModel

private val KuraDarkColorScheme = darkColorScheme(
    primary = Color(0xFF7AA2F7),
    background = Color(0xFF0B0C0E),
    surface = Color(0xFF14161A),
    surfaceVariant = Color(0xFF1C1F26),
    onBackground = Color(0xFFF2F4F8),
    onSurface = Color(0xFFF2F4F8),
    onSurfaceVariant = Color(0xFF9AA3B2),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        val app = application as KuraApplication
        val siteSource = app.pttBeautySource

        setContent {
            MaterialTheme(colorScheme = KuraDarkColorScheme) {
                var selectedPost by remember { mutableStateOf<PostSummary?>(null) }

                val feedViewModel: FeedViewModel = viewModel(
                    factory = FeedViewModel.factory(siteSource),
                )

                var activeReaderVm by remember { mutableStateOf<ReaderViewModel?>(null) }

                val verificationLauncher = rememberLauncherForActivityResult(
                    contract = WebViewVerificationContract(),
                ) { completed ->
                    if (completed) {
                        if (selectedPost != null) {
                            activeReaderVm?.loadDetail()
                        } else {
                            feedViewModel.refresh()
                        }
                    }
                }

                val currentPost = selectedPost
                if (currentPost == null) {
                    FeedScreen(
                        viewModel = feedViewModel,
                        onPostClick = { post -> selectedPost = post },
                        onRequestVerification = { url, siteName, reason ->
                            verificationLauncher.launch(
                                WebViewVerificationRequest(
                                    url = url,
                                    siteName = siteName,
                                    reason = reason,
                                ),
                            )
                        },
                    )
                } else {
                    BackHandler {
                        activeReaderVm = null
                        selectedPost = null
                    }
                    val readerViewModel: ReaderViewModel = viewModel(
                        key = "reader-${currentPost.id}",
                        factory = ReaderViewModel.factory(siteSource, currentPost),
                    )
                    activeReaderVm = readerViewModel
                    ReaderScreen(
                        viewModel = readerViewModel,
                        smartPrefetcher = app.smartPrefetcher,
                        onBack = {
                            activeReaderVm = null
                            selectedPost = null
                        },
                        onOpenInWebView = { url, siteName, reason ->
                            verificationLauncher.launch(
                                WebViewVerificationRequest(
                                    url = url,
                                    siteName = siteName,
                                    reason = reason,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}
