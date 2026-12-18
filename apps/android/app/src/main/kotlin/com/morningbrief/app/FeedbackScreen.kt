package com.morningbrief.app

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.morningbrief.core.data.AppDataContainer
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconAction
import com.morningbrief.core.designsystem.MBIconActionStyle
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.network.FeedbackAttachmentRequest
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

private val feedbackCategories = listOf("内容错误", "播放问题", "功能建议", "其他")

/** T06375 / REQ-026 P1：与后端 feedback_attachment_service 的上限保持一致。 */
private const val MAX_FEEDBACK_ATTACHMENTS = 3
private const val MAX_FEEDBACK_ATTACHMENT_BYTES = 2 * 1024 * 1024
private const val MAX_FEEDBACK_ATTACHMENT_TOTAL_BYTES = 4 * 1024 * 1024

private val PNG_MAGIC = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
private val RIFF_MAGIC = byteArrayOf(0x52, 0x49, 0x46, 0x46)
private val WEBP_MAGIC = byteArrayOf(0x57, 0x45, 0x42, 0x50)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedbackScreen(container: AppDataContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("feedback_local", android.content.Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var records by remember { mutableStateOf(loadFeedback(prefs)) }
    var category by remember { mutableStateOf(feedbackCategories.first()) }
    var text by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var attachments by remember { mutableStateOf<List<PendingAttachment>>(emptyList()) }
    var confirmUpload by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    // 最近一份脱敏崩溃栈（崩溃日志附件只能从本机已有记录里选，不读取用户任意文件）
    val crashLogText = remember { CrashStore(context).recent().firstOrNull() }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bytes = readLimitedBytes(context.contentResolver, uri, MAX_FEEDBACK_ATTACHMENT_BYTES)
            val mime = bytes?.let { detectImageMime(it) }
            when {
                bytes == null -> message = "读取图片失败或图片超过 2MB"
                mime == null -> message = "仅支持 PNG、JPEG、WebP 截图"
                attachments.sumOf { it.bytes.size } + bytes.size > MAX_FEEDBACK_ATTACHMENT_TOTAL_BYTES ->
                    message = "附件总大小不能超过 4MB"
                else -> {
                    val ext = when (mime) {
                        "image/png" -> ".png"
                        "image/jpeg" -> ".jpg"
                        else -> ".webp"
                    }
                    attachments = attachments + PendingAttachment(
                        name = buildAttachmentName(uri.lastPathSegment, ext),
                        mime = mime,
                        bytes = bytes,
                    )
                    message = null
                }
            }
        }
    }

    fun submitNow() {
        val trimmed = text.trim()
        val contactValue = contact.trim().ifBlank { null }
        val pending = attachments
        uploading = true
        message = "正在提交…"
        scope.launch {
            val payload = pending.map {
                FeedbackAttachmentRequest(
                    name = it.name,
                    mime = it.mime,
                    contentBase64 = Base64.encodeToString(it.bytes, Base64.NO_WRAP),
                )
            }
            container.submitFeedback(category, trimmed, contactValue, payload).fold(
                onSuccess = { feedbackId ->
                    val record = FeedbackRecord(
                        id = feedbackId,
                        category = category,
                        text = trimmed,
                        contact = contact.trim(),
                        createdAt = System.currentTimeMillis(),
                        synced = true,
                    )
                    records = listOf(record) + records
                    saveFeedback(prefs, records)
                    text = ""
                    contact = ""
                    attachments = emptyList()
                    message = if (pending.isEmpty()) "已提交反馈 ${record.id}" else "已提交反馈 ${record.id}（含 ${pending.size} 个附件）"
                },
                onFailure = { error ->
                    val record = FeedbackRecord(
                        id = "FB-${System.currentTimeMillis().toString().takeLast(6)}",
                        category = category,
                        text = trimmed,
                        contact = contact.trim(),
                        createdAt = System.currentTimeMillis(),
                        synced = false,
                    )
                    records = listOf(record) + records
                    saveFeedback(prefs, records)
                    text = ""
                    contact = ""
                    attachments = emptyList()
                    message = if (pending.isEmpty()) {
                        "已保存到本机，服务端提交失败：${error.message}"
                    } else {
                        "已保存到本机（附件未保存），服务端提交失败：${error.message}"
                    }
                },
            )
            uploading = false
        }
    }

    if (confirmUpload) {
        AlertDialog(
            onDismissRequest = { confirmUpload = false },
            title = { Text("确认上传附件") },
            text = {
                Text(
                    "将随反馈上传 ${attachments.size} 个附件：\n" +
                        attachments.joinToString("\n") { "· ${it.name}（${formatAttachmentSize(it.bytes.size)}）" } +
                        "\n\n崩溃日志已在本机脱敏，附件不含 token/openid。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUpload = false
                        submitNow()
                    },
                    modifier = Modifier.testTag("feedback-confirm-upload"),
                ) { Text("确认上传") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUpload = false }) { Text("取消") }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("feedback-screen"),
        contentPadding = PaddingValues(bottom = MorningBriefSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg, vertical = MorningBriefSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MBIconAction(
                    icon = MBIcon.Back,
                    contentDescription = "返回",
                    onClick = onBack,
                )
                Text("意见反馈", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(MorningBriefSpacing.md), verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm)) {
                    Text("反馈分类", fontWeight = FontWeight.SemiBold)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
                    ) {
                        feedbackCategories.forEach { item ->
                            FilterChip(
                                selected = category == item,
                                onClick = { category = item },
                                label = { Text(item, maxLines = 1) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it; message = null },
                        modifier = Modifier.fillMaxWidth().testTag("feedback-input"),
                        placeholder = { Text("请描述问题或建议（至少 10 个字）") },
                        maxLines = 5,
                    )
                    OutlinedTextField(
                        value = contact,
                        onValueChange = { contact = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("联系方式（可选，便于回访）") },
                        singleLine = true,
                    )
                    Text("附件（可选，最多 3 个）", fontWeight = FontWeight.SemiBold)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                if (attachments.size >= MAX_FEEDBACK_ATTACHMENTS) {
                                    message = "最多添加 3 个附件"
                                } else {
                                    message = null
                                    imagePicker.launch("image/*")
                                }
                            },
                            enabled = attachments.size < MAX_FEEDBACK_ATTACHMENTS && !uploading,
                            modifier = Modifier.testTag("feedback-add-image"),
                        ) { Text("添加截图") }
                        TextButton(
                            onClick = {
                                if (crashLogText != null) {
                                    attachments = attachments + PendingAttachment(
                                        name = CRASH_LOG_ATTACHMENT_NAME,
                                        mime = "text/plain",
                                        bytes = crashLogText.toByteArray(Charsets.UTF_8),
                                    )
                                    message = null
                                }
                            },
                            enabled = crashLogText != null &&
                                attachments.size < MAX_FEEDBACK_ATTACHMENTS &&
                                attachments.none { it.name == CRASH_LOG_ATTACHMENT_NAME } &&
                                !uploading,
                            modifier = Modifier.testTag("feedback-add-log"),
                        ) { Text("附加最近崩溃日志") }
                    }
                    if (attachments.isEmpty()) {
                        Text(
                            if (crashLogText == null) {
                                "未添加附件；本机暂无崩溃日志可附加。"
                            } else {
                                "未添加附件；可附加本机最近 1 份已脱敏崩溃日志。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().testTag("feedback-attachment-list"),
                            verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs),
                        ) {
                            attachments.forEachIndexed { index, attachment ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
                                ) {
                                    if (attachment.mime.startsWith("image/")) {
                                        val preview = remember(attachment) {
                                            BitmapFactory.decodeByteArray(attachment.bytes, 0, attachment.bytes.size)?.asImageBitmap()
                                        }
                                        if (preview != null) {
                                            Image(
                                                bitmap = preview,
                                                contentDescription = "附件预览 ${attachment.name}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(48.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            attachment.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        val previewLine = if (attachment.mime == "text/plain") {
                                            attachment.bytes.toString(Charsets.UTF_8).lineSequence().firstOrNull().orEmpty().take(40)
                                        } else {
                                            ""
                                        }
                                        Text(
                                            formatAttachmentSize(attachment.bytes.size) +
                                                if (previewLine.isBlank()) "" else " · $previewLine",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                    MBIconAction(
                                        icon = MBIcon.Delete,
                                        contentDescription = "移除附件 ${attachment.name}",
                                        onClick = { attachments = attachments.filterIndexed { i, _ -> i != index } },
                                        style = MBIconActionStyle.Danger,
                                        enabled = !uploading,
                                        buttonSize = 40.dp,
                                        testTagName = "feedback-attachment-remove-$index",
                                    )
                                }
                            }
                        }
                    }
                    MBIconAction(
                        icon = MBIcon.Send,
                        contentDescription = "提交反馈",
                        onClick = {
                            val trimmed = text.trim()
                            when {
                                uploading -> Unit
                                trimmed.length < 10 -> message = "请至少填写 10 个字（与服务端校验一致）"
                                attachments.isNotEmpty() -> confirmUpload = true
                                else -> submitNow()
                            }
                        },
                        enabled = !uploading,
                        style = MBIconActionStyle.Pill,
                        modifier = Modifier.fillMaxWidth(),
                        testTagName = "feedback-submit",
                    )
                    message?.let {
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Text(
                "历史反馈（本机）",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (records.isEmpty()) {
            item {
                Text(
                    "还没有提交过反馈。",
                    modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(records, key = { it.id }) { record ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = MorningBriefSpacing.lg),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(MorningBriefSpacing.md)) {
                        Text("${record.id} · ${record.category} · ${if (record.synced) "已提交" else "待上传"}", fontWeight = FontWeight.SemiBold)
                        Text(record.text, style = MaterialTheme.typography.bodySmall)
                        Text(
                            formatFeedbackTime(record.createdAt) + if (record.contact.isBlank()) "" else " · ${record.contact}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            Text(
                "边界：可附加最多 3 个截图/脱敏崩溃日志（单个 ≤2MB、合计 ≤4MB），上传前会展示清单并请用户确认；离线失败只保留本机文字记录，不保存附件。",
                modifier = Modifier.padding(horizontal = MorningBriefSpacing.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val CRASH_LOG_ATTACHMENT_NAME = "crash-log.txt"

private data class PendingAttachment(
    val name: String,
    val mime: String,
    val bytes: ByteArray,
)

private data class FeedbackRecord(
    val id: String,
    val category: String,
    val text: String,
    val contact: String,
    val createdAt: Long,
    val synced: Boolean,
)

private fun loadFeedback(prefs: android.content.SharedPreferences): List<FeedbackRecord> =
    prefs.getString("records", null)?.split("\n")?.mapNotNull { line ->
        val parts = line.split("\u001F")
        if (parts.size < 5) null else FeedbackRecord(
            id = parts[0],
            category = parts[1],
            text = parts[2],
            contact = parts[3],
            createdAt = parts[4].toLongOrNull() ?: 0L,
            synced = parts.getOrNull(5) == "1",
        )
    }.orEmpty()

private fun saveFeedback(prefs: android.content.SharedPreferences, records: List<FeedbackRecord>) {
    prefs.edit().putString("records", records.joinToString("\n") {
        listOf(
            it.id,
            it.category,
            it.text.replace("\n", " ").replace("\u001F", " "),
            it.contact,
            it.createdAt.toString(),
            if (it.synced) "1" else "0",
        ).joinToString("\u001F")
    }).apply()
}

private fun formatFeedbackTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(millis))

private fun ByteArray.startsWithBytes(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

/** 只按魔数识别截图类型，与后端 _sniff_mime 口径一致；未命中返回 null。 */
internal fun detectImageMime(bytes: ByteArray): String? = when {
    bytes.startsWithBytes(PNG_MAGIC) -> "image/png"
    bytes.startsWithBytes(JPEG_MAGIC) -> "image/jpeg"
    bytes.size >= 12 && bytes.startsWithBytes(RIFF_MAGIC) && bytes.copyOfRange(8, 12).contentEquals(WEBP_MAGIC) -> "image/webp"
    else -> null
}

/** 读取选中图片：超过上限立即停止，避免把超大图片整个读进内存。 */
private fun readLimitedBytes(resolver: ContentResolver, uri: Uri, limit: Int): ByteArray? = try {
    resolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        var exceeded = false
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) {
                exceeded = true
                break
            }
            out.write(buffer, 0, read)
        }
        if (exceeded) null else out.toByteArray()
    }
} catch (_: Exception) {
    null
}

/** 展示用文件名：去掉路径与不安全字符，补上扩展名。 */
internal fun buildAttachmentName(raw: String?, ext: String): String {
    val base = raw.orEmpty().substringAfterLast('/')
        .replace(Regex("[^0-9A-Za-z._\\-\\u4e00-\\u9fff]+"), "_")
        .trim('_', '.', ' ')
    val stem = base.substringBeforeLast('.', base).trim('_', '.', ' ').ifBlank { "screenshot" }
    return stem.take(60) + ext
}

private fun formatAttachmentSize(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}