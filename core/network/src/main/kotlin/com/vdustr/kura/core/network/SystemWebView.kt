package com.vdustr.kura.core.network

import android.webkit.WebView

fun hasSystemWebView(): Boolean = WebView.getCurrentWebViewPackage() != null
