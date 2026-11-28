package com.vdustr.kura

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.vdustr.kura.core.network.KuraHttpClientFactory
import com.vdustr.kura.core.prefetch.NetworkPrefetchMode

@Composable
internal fun ReadingSettings(
    cacheMiB: Int,
    mode: NetworkPrefetchMode,
    onCacheChange: (Int) -> Unit,
    onModeChange: (NetworkPrefetchMode) -> Unit,
    onOrder: () -> Unit,
    onBackup: () -> Unit,
    reverse: Boolean,
    onReverse: (Boolean) -> Unit,
    pttMin: Int,
    onPttMin: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var userAgent by rememberSaveable { mutableStateOf(KuraHttpClientFactory.customUserAgent(context)) }
    val valid = KuraHttpClientFactory.validUserAgent(userAgent)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("設定") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = onOrder) { Text("來源排序與顯示") }
                Text("PTT 表特最低推文分數")
                com.vdustr.kura.feature.feed.PttPushFilterBar(pttMin, onPttMin)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("由右向左翻頁", modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = reverse, onCheckedChange = onReverse)
                }
                TextButton(onClick = onBackup) { Text("資料備份與還原") }
                Text("圖片快取上限", style = MaterialTheme.typography.titleSmall)
                Text("調低後會清理較少使用的快取，已封存的圖片會保留。")
                Column(Modifier.selectableGroup()) {
                    for (size in listOf(256, 512, 1024)) {
                        SettingOption(
                            if (size ==
                                1024
                            ) {
                                "1 GiB"
                            } else {
                                "$size MiB"
                            },
                            size == cacheMiB,
                        ) { onCacheChange(size) }
                    }
                }
                Text("背景預載", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                Text("控制提前載入的封面、文章與圖片。點開內容和手動封存仍可使用目前的網路。")
                Column(Modifier.selectableGroup()) {
                    for ((value, label) in listOf(
                        NetworkPrefetchMode.ALWAYS to "任何網路",
                        NetworkPrefetchMode.UNMETERED to "僅不限流量的網路",
                        NetworkPrefetchMode.DISABLED to "關閉預載",
                    )) {
                        SettingOption(label, value == mode) { onModeChange(value) }
                    }
                }
                OutlinedTextField(
                    value = userAgent,
                    onValueChange = { userAgent = it },
                    label = { Text("自訂 User-Agent") },
                    supportingText = { Text(if (valid) "留白使用裝置預設值。" else "請輸入最多 512 個可列印的 ASCII 字元。") },
                    isError = !valid,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                KuraHttpClientFactory.setCustomUserAgent(context, userAgent)
                onDismiss()
            }) { Text("完成") }
        },
    )
}

@Composable
private fun SettingOption(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
