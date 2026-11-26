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
import androidx.compose.runtime.LaunchedEffect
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

private data class LegalSection(val heading: String, val body: String)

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
    var sections by remember(kind) { mutableStateOf<List<LegalSection>>(emptyList()) }
    var loadError by remember(kind) { mutableStateOf<String?>(null) }
    val title = when (kind) {
        "privacy" -> "隐私政策"
        "terms" -> "用户协议"
        else -> "删除我的数据"
    }

    LaunchedEffect(kind) {
        val asset = when (kind) {
            "privacy" -> "legal/privacy_policy.md"
            "terms" -> "legal/terms.md"
            else -> return@LaunchedEffect
        }
        runCatching {
            withContext(Dispatchers.IO) {
                context.assets.open(asset).bufferedReader().use { it.readText() }
            }
        }.onSuccess { sections = parseLegalSections(it) }
            .onFailure { loadError = "协议全文加载失败，请重试" }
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
                sections.forEach { section ->
                    item { LegalCard(section.heading, section.body) }
                }
                loadError?.let { message ->
                    item { LegalCard("加载失败", message) }
                }
                item { LegalCard("权限说明", "网络：刷新节目与下载；通知：播放控制与更新提醒；前台服务：后台音频播放；存储：仅 app 私有目录，不申请广泛存储权限。不申请通讯录、定位、相机、麦克风或广告标识。") }
                item { LegalCard("AI 内容标识", "AI 生成文稿与摘要均带「AI 生成」标识和免责声明；来源链接保留原发布者；重要信息请以来源原文为准。") }
                item { LegalCard("数据删除", "本页可删除本机数据库（频道、节目缓存、收藏、进度、下载索引、搜索历史、评论）与 app 私有下载文件；已绑定账号的服务器数据通过服务端删除接口同步清理，未绑定账号不会上传任何数据。") }
                item {
                    Button(
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg).testTag("delete-local-data"),
                    ) { Text("删除本地数据") }
                }
            }
            "terms" -> {
                sections.forEach { section ->
                    item { LegalCard(section.heading, section.body) }
                }
                loadError?.let { message ->
                    item { LegalCard("加载失败", message) }
                }
            }
            else -> {
                item { LegalCard("将删除什么", "本地数据库（频道、节目缓存、收藏、进度、下载索引、搜索历史、评论）与 app 私有下载文件；本机反馈记录。") }
                item { LegalCard("不会删除什么", "已安装应用本身；未绑定账号时不存在服务端数据。已绑定账号的服务器数据由服务端删除接口处理，需联网并在账号服务接通后生效。") }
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
        if (kind == "privacy" || kind == "terms") {
            item {
                Text(
                    "公开地址（HTTPS）：https://github.com/wangnan05563/MorningBrief/blob/main/docs/legal/android-" +
                        if (kind == "privacy") "privacy.md" else "terms.md",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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

private fun parseLegalSections(markdown: String): List<LegalSection> {
    val sections = mutableListOf<LegalSection>()
    var heading = ""
    val body = StringBuilder()
    fun flush() {
        if (heading.isNotBlank() && body.isNotBlank()) {
            sections += LegalSection(heading, body.toString().trim())
        }
        heading = ""
        body.clear()
    }
    markdown.lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.startsWith("## ") -> {
                flush()
                heading = line.removePrefix("## ").trim()
            }
            line.startsWith("# ") || line.isBlank() -> Unit
            else -> body.append(line.replace("`", "").replace("**", "")).append('\n')
        }
    }
    flush()
    return sections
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
