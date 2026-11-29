package com.morningbrief.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface LegalBlock {
    data class Paragraph(val text: String) : LegalBlock
    data class Ordered(val number: String, val text: String) : LegalBlock
    data class Bullet(val text: String) : LegalBlock
}

private data class LegalSection(val heading: String, val blocks: List<LegalBlock>)

private data class LegalDocument(
    val title: String,
    val effectiveDate: String,
    val sections: List<LegalSection>,
)

@Composable
fun LegalScreen(
    container: AppDataContainer,
    kind: String,
    onBack: () -> Unit,
) {
    val colors = LocalMorningBriefColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteMessage by remember { mutableStateOf<String?>(null) }
    var document by remember(kind) { mutableStateOf<LegalDocument?>(null) }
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
        }.onSuccess { document = parseLegalDocument(it) }
            .onFailure { loadError = "协议全文加载失败，请重试" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page)
            .testTag("legal-$kind"),
    ) {
        MBCapsuleNav(
            title = title,
            leading = {
                MBIconButton(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("legal-list-$kind"),
            contentPadding = PaddingValues(
                top = MorningBriefSpacing.md,
                bottom = MorningBriefSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
        ) {
            document?.let { current ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MorningBriefDimensions.pagePadding),
                        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xxs),
                    ) {
                        Text(
                            text = current.title,
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.textPrimary,
                            modifier = Modifier.testTag("legal-title"),
                        )
                        Text(
                            text = "生效日期：${current.effectiveDate}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            modifier = Modifier.testTag("legal-effective-date"),
                        )
                    }
                }
            }

            when (kind) {
                "privacy" -> {
                    document?.sections?.forEachIndexed { index, section ->
                        item {
                            LegalCard(
                                title = section.heading,
                                blocks = section.blocks,
                                modifier = Modifier.testTag("legal-section-$index"),
                            )
                        }
                    }
                    loadError?.let { message ->
                        item { LegalCard("加载失败", listOf(LegalBlock.Paragraph(message))) }
                    }
                    item {
                        LegalCard(
                            "权限说明",
                            listOf(
                                LegalBlock.Paragraph(
                                    "网络：刷新节目与下载；通知：播放控制与更新提醒；前台服务：后台音频播放；存储：仅 app 私有目录，不申请广泛存储权限。不申请通讯录、定位、相机、麦克风或广告标识。",
                                ),
                            ),
                            modifier = Modifier.testTag("legal-supplement-permissions"),
                        )
                    }
                    item {
                        LegalCard(
                            "AI 内容标识",
                            listOf(
                                LegalBlock.Paragraph(
                                    "AI 生成文稿与摘要均带「AI 生成」标识和免责声明；来源链接保留原发布者；重要信息请以来源原文为准。",
                                ),
                            ),
                            modifier = Modifier.testTag("legal-supplement-ai"),
                        )
                    }
                    item {
                        LegalCard(
                            "数据删除",
                            listOf(
                                LegalBlock.Paragraph(
                                    "本页可删除本机数据库（频道、节目缓存、收藏、进度、下载索引、搜索历史、评论）与 app 私有下载文件；本页只处理本机数据，不会调用服务端。已绑定账号的服务器数据需在账号服务中另行申请删除，当前版本不会自动上传本地数据。",
                                ),
                            ),
                            modifier = Modifier.testTag("legal-supplement-delete"),
                        )
                    }
                    item {
                        Button(
                            onClick = { confirmDelete = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MorningBriefDimensions.pagePadding)
                                .testTag("delete-local-data"),
                        ) { Text("删除本地数据") }
                    }
                }
                "terms" -> {
                    document?.sections?.forEachIndexed { index, section ->
                        item {
                            LegalCard(
                                title = section.heading,
                                blocks = section.blocks,
                                modifier = Modifier.testTag("legal-section-$index"),
                            )
                        }
                    }
                    loadError?.let { message ->
                        item { LegalCard("加载失败", listOf(LegalBlock.Paragraph(message))) }
                    }
                }
                else -> {
                    item {
                        LegalCard(
                            "将删除什么",
                            listOf(
                                LegalBlock.Paragraph(
                                    "本地数据库（频道、节目缓存、收藏、进度、下载索引、搜索历史、评论）与 app 私有下载文件；本机反馈记录。",
                                ),
                            ),
                        )
                    }
                    item {
                        LegalCard(
                            "不会删除什么",
                            listOf(
                                LegalBlock.Paragraph(
                                    "已安装应用本身；本页不会调用服务端。已绑定账号的服务器数据需在账号服务中另行申请删除，本页不会自动上传或删除服务端数据。",
                                ),
                            ),
                        )
                    }
                    item {
                        Button(
                            onClick = { confirmDelete = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = MorningBriefDimensions.pagePadding)
                                .testTag("delete-all-data"),
                        ) { Text("删除我的本地数据") }
                    }
                }
            }

            deleteMessage?.let { message ->
                item {
                    Text(
                        message,
                        modifier = Modifier
                            .padding(horizontal = MorningBriefDimensions.pagePadding)
                            .testTag("legal-delete-message"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.brand,
                    )
                }
            }

            if (kind == "privacy" || kind == "terms") {
                item {
                    Text(
                        "公开地址（HTTPS）：https://github.com/wangnan05563/MorningBrief/blob/main/docs/legal/android-" +
                            if (kind == "privacy") "privacy.md" else "terms.md",
                        modifier = Modifier
                            .padding(horizontal = MorningBriefDimensions.pagePadding)
                            .testTag("legal-public-url"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("确认删除本地数据？") },
            text = { Text("删除后收藏、进度、下载与评论不可恢复，需要重新同步。") },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        confirmDelete = false
                        deleting = true
                        deleteMessage = null
                        scope.launch {
                            val error = runCatching {
                                val app = checkNotNull(
                                    context.applicationContext as? MorningBriefApplication,
                                ) { "应用上下文不可用" }
                                app.deleteLocalData()
                            }.exceptionOrNull()
                            deleting = false
                            deleteMessage = if (error == null) {
                                "本地数据已删除；当前内容为空，重启应用后会按初始化状态重建。"
                            } else {
                                "删除未完成，请重试：${error.message.orEmpty().take(80)}"
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm-delete-data"),
                ) { Text(if (deleting) "删除中…" else "确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

private val orderedItemPattern = Regex("""^(\d+)\.\s+(.+)$""")
private val bulletItemPattern = Regex("""^[-*]\s+(.+)$""")

private fun parseLegalDocument(markdown: String): LegalDocument {
    var title = ""
    var effectiveDate = ""
    val sections = mutableListOf<LegalSection>()
    var heading: String? = null
    val blocks = mutableListOf<LegalBlock>()
    val paragraph = StringBuilder()
    // 列表项后面的非空行视为该条目的续行，直到空行或下一列表项；避免把一句话拆成多段。
    var continuationListIndex: Int? = null

    fun flushParagraph() {
        val text = cleanLegalText(paragraph.toString())
        if (text.isNotBlank()) blocks += LegalBlock.Paragraph(text)
        paragraph.clear()
    }

    fun flushSection() {
        flushParagraph()
        continuationListIndex = null
        heading?.takeIf { it.isNotBlank() }?.let { current ->
            sections += LegalSection(current, blocks.toList())
        }
        heading = null
        blocks.clear()
    }

    markdown.lineSequence().forEach { raw ->
        val line = raw.trim()
        val ordered = orderedItemPattern.matchEntire(line)
        val bullet = bulletItemPattern.matchEntire(line)
        when {
            line.startsWith("# ") && title.isBlank() -> {
                title = cleanLegalText(line.removePrefix("# "))
            }
            line.startsWith("## ") -> {
                flushSection()
                heading = cleanLegalText(line.removePrefix("## "))
            }
            heading == null && line.startsWith("生效日期") -> {
                effectiveDate = cleanLegalText(
                    line.removePrefix("生效日期").trim().removePrefix("：").trim(),
                )
            }
            line.isBlank() -> {
                flushParagraph()
                continuationListIndex = null
            }
            heading == null -> Unit
            ordered != null -> {
                flushParagraph()
                blocks += LegalBlock.Ordered(ordered.groupValues[1], cleanLegalText(ordered.groupValues[2]))
                continuationListIndex = blocks.lastIndex
            }
            bullet != null -> {
                flushParagraph()
                blocks += LegalBlock.Bullet(cleanLegalText(bullet.groupValues[1]))
                continuationListIndex = blocks.lastIndex
            }
            else -> {
                val listIndex = continuationListIndex
                val cleaned = cleanLegalText(line)
                if (listIndex != null && listIndex == blocks.lastIndex) {
                    blocks[listIndex] = when (val block = blocks[listIndex]) {
                        is LegalBlock.Ordered -> block.copy(text = joinLegalText(block.text, cleaned))
                        is LegalBlock.Bullet -> block.copy(text = joinLegalText(block.text, cleaned))
                        is LegalBlock.Paragraph -> block
                    }
                } else {
                    val current = paragraph.toString()
                    paragraph.clear()
                    paragraph.append(joinLegalText(current, cleaned))
                }
            }
        }
    }
    flushSection()
    return LegalDocument(title = title, effectiveDate = effectiveDate, sections = sections)
}

/**
 * 拼接被硬换行拆开的同段文本：中文/全角字符之间直接相连，英文与数字之间保留一个空格。
 */
private fun joinLegalText(left: String, right: String): String {
    if (left.isBlank()) return right
    if (right.isBlank()) return left
    val leftChar = left.last()
    val rightChar = right.first()
    val noSpace = leftChar.isCjkOrFullWidth() || rightChar.isCjkOrFullWidth() ||
        rightChar in ",.;:!?，。；：！？、"
    return if (noSpace) left + right else "$left $right"
}

private fun Char.isCjkOrFullWidth(): Boolean =
    code in 0x3000..0x303F ||
        code in 0x4E00..0x9FFF ||
        code in 0xFF00..0xFFEF

private fun cleanLegalText(raw: String): String =
    raw.replace("`", "").replace("**", "").trim()

@Composable
private fun LegalCard(
    title: String,
    blocks: List<LegalBlock>,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMorningBriefColors.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = MorningBriefDimensions.pagePadding),
        shape = RoundedCornerShape(MorningBriefDimensions.cornerLarge),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.padding(MorningBriefSpacing.md),
            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
            )
            LegalBlocks(blocks)
        }
    }
}

@Composable
private fun LegalBlocks(blocks: List<LegalBlock>) {
    val colors = LocalMorningBriefColors.current
    Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
        blocks.forEach { block ->
            when (block) {
                is LegalBlock.Paragraph -> Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                )
                is LegalBlock.Ordered -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "${block.number}.",
                        modifier = Modifier.widthIn(min = 30.dp).padding(end = 4.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.brand,
                        textAlign = TextAlign.End,
                    )
                    Text(
                        text = block.text,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
                is LegalBlock.Bullet -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "•",
                        modifier = Modifier.widthIn(min = 30.dp).padding(end = 4.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.brand,
                    )
                    Text(
                        text = block.text,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}
