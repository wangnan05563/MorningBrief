package com.morningbrief.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.morningbrief.core.designsystem.MBBottomTabBar
import com.morningbrief.core.designsystem.MBBottomTabItem
import com.morningbrief.core.designsystem.MBCapsuleNav
import com.morningbrief.core.designsystem.MBChip
import com.morningbrief.core.designsystem.MBContinueCard
import com.morningbrief.core.designsystem.MBCoverPlaceholder
import com.morningbrief.core.designsystem.MBEmptyState
import com.morningbrief.core.designsystem.MBHeroCard
import com.morningbrief.core.designsystem.MBIcon
import com.morningbrief.core.designsystem.MBIconButton
import com.morningbrief.core.designsystem.MBIconVector
import com.morningbrief.core.designsystem.MBMiniPlayer
import com.morningbrief.core.designsystem.MBProgressBar
import com.morningbrief.core.designsystem.MBProgressRing
import com.morningbrief.core.designsystem.MBSectionHeader
import com.morningbrief.core.designsystem.MBSettingRow
import com.morningbrief.core.designsystem.MBStatCard
import com.morningbrief.core.designsystem.MBStoryRow
import com.morningbrief.core.designsystem.MBToast
import com.morningbrief.core.designsystem.MBUpdateCard
import com.morningbrief.core.designsystem.LocalMorningBriefColors
import com.morningbrief.core.designsystem.MorningBriefDimensions
import com.morningbrief.core.designsystem.MorningBriefSpacing
import com.morningbrief.core.designsystem.MorningBriefTheme

/** Debug-only 组件展厅：用于在模拟器上验证 17 个核心组件可独立渲染。 */
class ComponentGalleryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MorningBriefTheme(dynamicColor = false) {
                ComponentGalleryScreen()
            }
        }
    }
}

@Composable
private fun ComponentGalleryScreen() {
    val colors = LocalMorningBriefColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.page),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = MorningBriefSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.md),
    ) {
        item {
            MBCapsuleNav(
                title = "组件展厅",
                leading = {
                    MBIconButton(icon = MBIcon.Back, contentDescription = "返回", onClick = {})
                },
                trailing = {
                    MBIconButton(icon = MBIcon.Search, contentDescription = "搜索", onClick = {})
                    MBIconButton(icon = MBIcon.More, contentDescription = "更多", onClick = {})
                },
            )
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefDimensions.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                MBIconVector(MBIcon.Sun, colors.brand)
                MBIconVector(MBIcon.Refresh, colors.textSecondary)
                MBIconVector(MBIcon.Person, colors.textSecondary)
                MBIconVector(MBIcon.Heart, colors.danger)
                MBIconVector(MBIcon.Download, colors.brand)
                MBIconVector(MBIcon.Comment, colors.textSecondary)
            }
        }
        item { MBSectionHeader("导航与 Tab", action = "全部", onAction = {}) }
        item {
            MBBottomTabBar(
                items = listOf(
                    MBBottomTabItem("今日", false, {}) { selected -> MBIconVector(MBIcon.Sun, if (selected) colors.brand else colors.textSecondary) },
                    MBBottomTabItem("频道更新", false, {}) { selected -> MBIconVector(MBIcon.Refresh, if (selected) colors.brand else colors.textSecondary) },
                    MBBottomTabItem("我的", true, {}) { selected -> MBIconVector(MBIcon.Person, if (selected) colors.brand else colors.textSecondary) },
                ),
            )
        }
        item {
            Row(
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                horizontalArrangement = Arrangement.spacedBy(MorningBriefSpacing.sm),
            ) {
                MBChip("我的偏爱", true, {})
                MBChip("全部", false, {})
                MBChip("科技前沿", false, {})
            }
        }
        item { MBSectionHeader("卡片", subtitle = "Hero / 继续收听 / 精选 / 更新") }
        item {
            MBHeroCard(modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding)) {
                Column(verticalArrangement = Arrangement.spacedBy(MorningBriefSpacing.xs)) {
                    Text("今日焦点 · 科技前沿", style = MaterialTheme.typography.labelLarge, color = colors.heroInk)
                    Text("AI 周报：端侧模型与轻量智能体", style = MaterialTheme.typography.titleLarge, color = colors.heroInk)
                    Text("20 分钟 · 07:00 · 12.4k 次收听", style = MaterialTheme.typography.bodySmall, color = colors.heroInk)
                }
            }
        }
        item {
            MBContinueCard(
                title = "AI 周报：端侧模型与轻量智能体",
                subtitle = "继续收听 · 还剩 11:35",
                progress = 0.42f,
                remaining = "11:35",
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                onClick = {},
                onContinue = {},
                leading = {
                    MBCoverPlaceholder(
                        label = "AI",
                        seed = "tech",
                        modifier = Modifier.size(44.dp),
                    )
                },
            )
        }
        item {
            MBStoryRow(
                title = "城市更新：把旧厂房变成周末目的地",
                meta = "城市观察 · 18:00 · 今天 06:45",
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                onClick = {},
                leading = { MBCoverPlaceholder("城", "city", Modifier.size(44.dp)) },
            )
        }
        item {
            MBUpdateCard(
                title = "11月27日 · 科技前沿",
                meta = "0 播放 · 20:00",
                progress = 0.36f,
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                onClick = {},
                leading = { MBCoverPlaceholder("科", "tech", Modifier.size(56.dp)) },
                statusText = "已听 36%",
            )
        }
        item {
            Row(
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MBProgressRing(progress = 0.42f)
                Spacer(Modifier.width(MorningBriefSpacing.md))
                MBProgressBar(progress = 0.62f, modifier = Modifier.weight(1f))
            }
        }
        item {
            MBSettingRow(
                title = "动态取色（演示）",
                subtitle = "普通控件跟随取色，品牌 Hero 保持不变",
                trailing = { Switch(checked = true, onCheckedChange = {}) },
            )
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MorningBriefDimensions.pagePadding),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                MBStatCard("1450", "收听分钟")
                MBStatCard("42", "收听徽章")
                MBStatCard("18", "收藏")
                MBStatCard("7", "连续晨听")
            }
        }
        item {
            MBMiniPlayer(
                title = "AI 周报：端侧模型与轻量智能体",
                status = "正在播放 · 08:25 / 20:00",
                progress = 0.42f,
                modifier = Modifier.padding(horizontal = MorningBriefDimensions.pagePadding),
                cover = { MBCoverPlaceholder("AI", "tech", Modifier.size(40.dp)) },
                onClick = {},
                onToggle = {},
                isPlaying = true,
                onNext = {},
            )
        }
        item { MBToast("已切换深色模式") }
        item { MBEmptyState("这个分类还没有更新", "稍后刷新，或去首页发现新的频道。", action = "去首页", onAction = {}) }
    }
}
