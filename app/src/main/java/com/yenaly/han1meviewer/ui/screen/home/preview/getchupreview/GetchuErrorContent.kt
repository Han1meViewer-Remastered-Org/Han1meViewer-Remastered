package com.yenaly.han1meviewer.ui.screen.home.preview.getchupreview

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.yenaly.han1meviewer.R
import com.yenaly.han1meviewer.ui.component.content.ErrorContent
import com.yenaly.han1meviewer.util.httpStatusCode
import com.yenaly.han1meviewer.util.toErrorCodeText
import com.yenaly.han1meviewer.util.toNetworkErrorMessageRes

/**
 * Getchu 页面的加载失败提示。
 * 内置 Hosts 和镜像站点只作用于 Hanime，这里改用 Getchu 自己的网络环境建议。
 */
@Composable
internal fun GetchuErrorContent(
    throwable: Throwable?,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        ErrorContent(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            message = throwable?.toGetchuErrorMessage(context)
                ?: context.getString(R.string.getchu_error_network_hint),
            errorCode = throwable?.toErrorCodeText(context),
            onRetry = onRetry,
        )
    }
}

private fun Throwable.toGetchuErrorMessage(context: Context): String {
    val primaryRes = when (httpStatusCode()) {
        403 -> R.string.getchu_error_forbidden
        404 -> R.string.home_error_not_found
        in 500..599 -> R.string.home_error_server_unavailable
        else -> toNetworkErrorMessageRes()
    }
    return context.getString(primaryRes) + "\n\n" +
            context.getString(R.string.getchu_error_network_hint)
}
