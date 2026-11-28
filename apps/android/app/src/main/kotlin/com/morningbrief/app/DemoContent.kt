package com.morningbrief.app

import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
import com.morningbrief.core.model.EpisodeSource
import com.morningbrief.core.model.ScriptCue
import java.time.LocalDate
import kotlinx.coroutines.flow.first

/**
 * 调试包首次启动的本地示例内容：让无后端环境也能验证首页/详情/播放器。
 * release 不执行（由 BuildConfig.DEBUG 控制）。
 */
object DemoContent {
    private const val AUDIO = "asset:///demo_tone.wav"

    suspend fun seedIfEmpty(repository: ContentRepository) {
        if (repository.channels().first().isNotEmpty()) return
        val todayDate = LocalDate.now()
        val today = todayDate.toString()
        val newsScript = listOf(
            "今天最值得关注的是城市更新专项资金的落地节奏。多地开始把老旧小区改造与社区服务补短板合并推进，重点不再是单一工程，而是后续运营。",
            "第二条与 AI 治理有关。监管部门强调生成内容标识与平台责任，企业需要在产品上线前补齐内容审核和投诉通道。",
            "最后是一条与通勤相关的公共服务调整。地铁接驳与公交时刻正在做联动优化，早高峰换乘时间预计缩短。",
        )
        val techScript = listOf(
            "本周最明显的变化是端侧模型开始进入日常工具。手机与笔记本可以在本地完成摘要、翻译和简单编排，延迟更低，隐私成本也更可控。",
            "轻量智能体则把多个单点能力串成工作流。它不再只回答一个问题，而是根据目标拆解步骤、调用工具，并在失败时回退。",
            "对产品团队来说，关键不再是模型参数，而是如何设计可观测的任务状态和清晰的失败提示。",
        )
        val channels = listOf(
            Channel("ch-news", "新闻早报", ChannelType.NEWS, null, "每天 18:00 更新，3 分钟听完今日要闻", true),
            Channel("ch-books", "每日听书", ChannelType.AUDIOBOOK, null, "每天一章，把书读薄", true),
            Channel("ch-english", "英语晨读", ChannelType.COURSE, null, "10 分钟英语精听", false),
            Channel("ch-tech", "科技前沿", ChannelType.NEWS, null, "AI 与产品动态精选", false),
        )
        repository.replaceChannels(channels)
        val episodes = listOf(
            Episode(
                "ep-news-today", "ch-news", "今日要闻：城市更新与 AI 治理新进展", today, 1_800_000L,
                AUDIO, null, null, "本期梳理今天最重要的三条新闻，并给出背景解读。", ChannelType.NEWS, 0L,
                script = newsScript,
                scriptCues = demoScriptCues(newsScript),
                sources = listOf(
                    EpisodeSource("城市更新专项资金进入实施阶段", "https://example.com/city-update", "城市观察"),
                    EpisodeSource("生成式内容标识要求发布", "https://example.com/ai-label", "政策简报"),
                    EpisodeSource("早高峰接驳时刻优化", "https://example.com/commute", "公共服务台"),
                ),
                aiDisclaimer = "本节目由 AI 汇总公开报道生成，事实请以原始来源为准。",
                commentCount = 12,
            ),
            Episode(
                "ep-books-today", "ch-books", "《思考，快与慢》第 12 章", today, 1_500_000L,
                AUDIO, null, null, "系统二如何纠正直觉偏差，以及它在日常决策中的用法。", ChannelType.AUDIOBOOK, 0L,
            ),
            Episode(
                "ep-english-today", "ch-english", "晨读 041：How to Start a Better Morning", today, 720_000L,
                AUDIO, null, null, "跟读 + 重点表达 + 一分钟复述。", ChannelType.COURSE, 0L,
            ),
            Episode(
                "ep-tech-today", "ch-tech", "AI 周报：端侧模型与轻量智能体", today, 1_200_000L,
                AUDIO, null, null, "端侧推理、智能体编排与本周产品更新。", ChannelType.NEWS, 0L,
                script = techScript,
                scriptCues = demoScriptCues(techScript),
                sources = listOf(
                    EpisodeSource("端侧推理的工程进展", "https://example.com/on-device", "技术周刊"),
                    EpisodeSource("智能体编排的产品实践", "https://example.com/agents", "产品观察"),
                ),
                aiDisclaimer = "本节目由 AI 辅助生成，涉及产品判断的部分仅供讨论。",
                commentCount = 6,
            ),
            Episode(
                "ep-news-yesterday", "ch-news", "昨日回顾：城市交通与公共服务", todayDate.minusDays(1).toString(), 1_700_000L,
                AUDIO, null, null, "三条城市治理新闻的后续追踪。", ChannelType.NEWS, 0L,
            ),
            Episode(
                "ep-books-yesterday", "ch-books", "《思考，快与慢》第 11 章", todayDate.minusDays(1).toString(), 1_600_000L,
                AUDIO, null, null, "锚定效应与可得性启发。", ChannelType.AUDIOBOOK, 0L,
            ),
            Episode(
                "ep-english-yesterday", "ch-english", "晨读 040：Small Talk at Work", todayDate.minusDays(1).toString(), 680_000L,
                AUDIO, null, null, "办公室寒暄的三种自然开场。", ChannelType.COURSE, 0L,
            ),
            Episode(
                "ep-tech-yesterday", "ch-tech", "产品观察：效率工具的下一站", todayDate.minusDays(1).toString(), 1_100_000L,
                AUDIO, null, null, "从单点工具到工作流编排。", ChannelType.NEWS, 0L,
            ),
        )
        repository.replaceEpisodes(episodes)
    }

    /**
     * T06564 调试包专用模拟时间轴：demo_tone.wav 实际约 20 秒，按段落数量均分。
     * 生产文稿必须由内容侧下发逐句时间，禁止客户端按字数估算。
     */
    private fun demoScriptCues(script: List<String>): List<ScriptCue> {
        if (script.isEmpty()) return emptyList()
        val span = DEMO_AUDIO_MS / script.size
        return script.mapIndexed { index, text ->
            ScriptCue(
                text = text,
                startMs = index * span,
                endMs = if (index == script.lastIndex) DEMO_AUDIO_MS else (index + 1) * span,
            )
        }
    }

    private const val DEMO_AUDIO_MS = 20_000L
}
