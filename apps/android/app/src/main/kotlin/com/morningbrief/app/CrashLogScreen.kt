package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MBIcon

/** T06375：只读展示最近 3 份脱敏崩溃栈，可一键清除。 */
@Composable
fun CrashLogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CrashStore(context) }
    var stacks by remember { mutableStateOf(store.recent()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(MorningBriefSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Text("崩溃记录（最多 3 份）", style = MaterialTheme.typography.headlineSmall)
            Text("已脱敏 URL、本机路径、文件名、邮箱、Token、openid 与长设备标识。", style = MaterialTheme.typography.bodySmall)
        }
        if (stacks.isEmpty()) {
            item { Text("暂无崩溃记录。") }
        }
        items(stacks) { stack ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(stack, modifier = Modifier.padding(MorningBriefSpacing.md), style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            MBIconAction(
                icon = MBIcon.Delete,
                contentDescription = "清除全部崩溃记录",
                onClick = { store.clear(); stacks = emptyList() },
                style = MBIconActionStyle.Danger,
                modifier = Modifier.fillMaxWidth(),
            )
            MBIconAction(
                icon = MBIcon.Back,
                contentDescription = "返回",
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
