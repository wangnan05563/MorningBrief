package com.morningbrief.app

import android.content.Context

data class LocalComment(
    val id: String,
    val episodeId: String,
    val author: String,
    val text: String,
    val likes: Int,
    val liked: Boolean,
    val mine: Boolean,
    val createdAt: Long,
)

/**
 * T06374 原型：评论本地分页/点赞/敏感词过滤/删除。
 * 真实评论接口未定，本轮用 SharedPreferences 做设备内闭环，后续替换为后端。
 */
class CommentStore(context: Context) {
    private val prefs = context.getSharedPreferences("local_comments", Context.MODE_PRIVATE)
    private val pageSize = 5
    private val sensitiveWords = listOf("傻", "蠢", "垃圾", "广告", "加微信", "代购", "赌博", "违法")

    fun load(episodeId: String): List<LocalComment> {
        val raw = prefs.getString("comments_$episodeId", null)
        if (raw.isNullOrBlank()) {
            val seeded = seed(episodeId)
            save(episodeId, seeded)
            return seeded
        }
        return raw.split("\n").mapNotNull(::parse)
    }

    fun page(episodeId: String, page: Int): List<LocalComment> =
        load(episodeId).take((page + 1) * pageSize)

    fun total(episodeId: String): Int = load(episodeId).size

    fun add(episodeId: String, text: String): Result<LocalComment> {
        val trimmed = text.trim()
        if (trimmed.length !in 1..200) return Result.failure(IllegalArgumentException("评论需要 1–200 个字符"))
        val hit = sensitiveWords.firstOrNull { trimmed.contains(it, ignoreCase = true) }
        if (hit != null) return Result.failure(IllegalArgumentException("评论包含不适合发布的内容：$hit"))
        val comment = LocalComment(
            id = "c-${System.currentTimeMillis()}",
            episodeId = episodeId,
            author = "我",
            text = trimmed,
            likes = 0,
            liked = false,
            mine = true,
            createdAt = System.currentTimeMillis(),
        )
        save(episodeId, listOf(comment) + load(episodeId))
        return Result.success(comment)
    }

    fun toggleLike(episodeId: String, id: String): List<LocalComment> {
        val updated = load(episodeId).map { comment ->
            if (comment.id == id) {
                comment.copy(liked = !comment.liked, likes = comment.likes + if (comment.liked) -1 else 1)
            } else {
                comment
            }
        }
        save(episodeId, updated)
        return updated
    }

    fun delete(episodeId: String, id: String): Boolean {
        val current = load(episodeId)
        val target = current.firstOrNull { it.id == id } ?: return false
        if (!target.mine) return false
        save(episodeId, current.filterNot { it.id == id })
        return true
    }

    private fun save(episodeId: String, comments: List<LocalComment>) {
        prefs.edit().putString("comments_$episodeId", comments.joinToString("\n") { encode(it) }).apply()
    }

    private fun encode(comment: LocalComment): String = listOf(
        comment.id,
        comment.episodeId,
        comment.author,
        comment.text.replace("\u001F", " ").replace("\n", " "),
        comment.likes.toString(),
        if (comment.liked) "1" else "0",
        if (comment.mine) "1" else "0",
        comment.createdAt.toString(),
    ).joinToString("\u001F")

    private fun parse(raw: String): LocalComment? {
        val parts = raw.split("\u001F")
        if (parts.size < 8) return null
        return LocalComment(
            id = parts[0],
            episodeId = parts[1],
            author = parts[2],
            text = parts[3],
            likes = parts[4].toIntOrNull() ?: 0,
            liked = parts[5] == "1",
            mine = parts[6] == "1",
            createdAt = parts[7].toLongOrNull() ?: 0L,
        )
    }

    private fun seed(episodeId: String): List<LocalComment> {
        val base = System.currentTimeMillis() - 6 * 60 * 60 * 1000L
        val texts = listOf(
            "早上通勤听完，信息密度刚好。",
            "希望多讲一点端侧模型的功耗。",
            "本期来源可靠，已经收藏。",
            "播音速度可以再慢一点吗？",
            "听到 12 分钟那段很有启发。",
            "建议增加文字稿跳转。",
            "每天早上的固定节目。",
            "这个话题能不能做成系列？",
            "背景音乐有点抢人声。",
            "听完顺手分享给同事了。",
            "希望下一期讲讲隐私边界。",
            "已听完，打卡。",
        )
        return texts.mapIndexed { index, text ->
            LocalComment(
                id = "seed-$episodeId-$index",
                episodeId = episodeId,
                author = if (index % 3 == 0) "早听用户" else "听众${index + 1}",
                text = text,
                likes = 12 - index,
                liked = false,
                mine = false,
                createdAt = base + index * 20 * 60 * 1000L,
            )
        }
    }
}
