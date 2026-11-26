package com.morningbrief.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LegalScreen(
    container: AppDataContainer,
    kind: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteMessage by remember { mutableStateOf<String?>(null) }
    val title = when (kind) {
        "privacy" -> "隐私政策"
        "terms" -> "用户协议"
        else -> "删除我的数据"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("legal-$kind"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("返回") }
                Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        when (kind) {
            "privacy" -> {
                item { LegalCard("我们收集什么", "仅设备标识、频道订阅、收藏、播放进度与下载索引。语音与文稿内容默认来自本地缓存；不采集通讯录、位置和相册。") }
                item { LegalCard("权限说明", "网络：刷新节目与下载；通知：播放控制与更新提醒；前台服务：后台音频播放；存储：仅 app 私有目录，不申请广泛存储权限。") }
                item { LegalCard("AI 内容标识", "AI 生成文稿与摘要均带「AI 生成」标识和免责声明；来源链接保留原发布者。") }
                item { LegalCard("数据删除", "可在本页删除本地数据；真实账号注销需后端接口上线后提供。") }
                item {
                    Button(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg).testTag("delete-local-data"),
                    ) { Text("删除本地数据") }
                }
            }
            "terms" -> {
                item { LegalCard("服务范围", "MorningBrief 提供新闻、听书与课程音频的聚合播放。内容版权归原发布者，App 仅做个人收听。") }
                item { LegalCard("账号与同步", "配对码用于绑定多端；请在可信设备上操作，勿向他人透露 6 位码。") }
                item { LegalCard("用户内容", "评论需遵守法律法规；含广告、辱骂、违法信息会被本地敏感词拦截。") }
                item { LegalCard("免责声明", "AI 摘要可能存在误差，重要信息请以来源原文为准。") }
            }
            else -> {
                item { LegalCard("将删除什么", "本地数据库（频道、节目缓存、收藏、进度、下载索引、搜索历史、评论）与 app 私有下载文件；本机反馈记录。") }
                item { LegalCard("不会删除什么", "已安装应用本身；真实服务端账号数据（当前后端未接入，无法代为删除）。") }
                item {
                    Button(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg).testTag("delete-all-data"),
                    ) { Text("删除我的本地数据") }
                }
                deleteMessage?.let { message ->
                    item {
                        Text(
                            message,
                            modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
        item {
            Text(
                "协议为本地原型文本，正式上线前需法务审核并替换为可公开访问的 HTTPS 页面。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认删除本地数据？") },
            text = { Text("删除后收藏、进度、下载与评论不可恢复，需要重新同步。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            container.contentRepository.allDownloadRecords().forEach { record ->
                                container.downloadManager.delete(record.episodeId)
                            }
                            container.database.clearAllTables()
                            context.getSharedPreferences("feedback_local", android.content.Context.MODE_PRIVATE).edit().clear().apply()
                            context.getSharedPreferences("local_comments", android.content.Context.MODE_PRIVATE).edit().clear().apply()
                            context.getSharedPreferences("pairing_local", android.content.Context.MODE_PRIVATE).edit().clear().apply()
                        }
                        deleteMessage = "本地数据已删除。返回首页后会重新初始化 demo 内容。"
                    }
                }, modifier = Modifier.testTag("confirm-delete-data")) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun LegalCard(title: String, body: String) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
