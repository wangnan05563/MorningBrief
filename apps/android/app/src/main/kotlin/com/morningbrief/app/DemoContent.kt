package com.morningbrief.app

import com.morningbrief.core.data.ContentRepository
import com.morningbrief.core.model.Channel
import com.morningbrief.core.model.ChannelType
import com.morningbrief.core.model.Episode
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
}
