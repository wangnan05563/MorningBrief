<template>
  <div data-guide="channels-page" class="page-container channel-management">
    <!-- 工具栏：搜索/状态筛选（所有角色可用）+ 新增按钮（仅 admin 可见） -->
    <div class="top-bar">
      <div class="list-filters">
        <el-input
          v-model="keyword"
          placeholder="搜索频道名称 / 描述 / 类型"
          aria-label="搜索频道"
          clearable
          style="width: 260px"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-select v-model="statusFilter" aria-label="按状态筛选频道" style="width: 140px">
          <el-option label="全部状态" value="all" />
          <el-option label="启用" value="active" />
          <el-option label="停用" value="inactive" />
        </el-select>
      </div>
      <IconButton v-if="canOperate" type="primary" :icon="Plus" label="新增频道" desc="新建一个频道" inline-text="新增频道" @click="openCreate" />
    </div>

    <el-card shadow="never">
      <!-- T02496（FR-UX-302）：接口失败不再伪装成「暂无频道」 -->
      <ListLoadError
        v-if="listError"
        :message="listError"
        :retrying="retryingList"
        :stale="list.length > 0"
        @retry="retryLoadList"
      />
      <el-table data-guide="channels-table" :data="pagedList" v-loading="loading" stripe>
        <el-table-column prop="name" label="名称" width="96" show-overflow-tooltip />
        <el-table-column prop="description" label="描述" width="106" show-overflow-tooltip />
        <!-- UI 评审（2026-11-19）：类型与广告合并，避免 12 列在 1440 下把创建时间挤出视野；C23/T02504：type_label 是运营在表单里填的值，列表必须优先显示它，未填时回落到 channel_type 的字典文案 -->
        <el-table-column label="类型 / 广告" width="124">
          <template #default="{ row }">
            <el-tag :type="enumTagType(CHANNEL_TYPE, row.channel_type)" effect="plain" size="small">
              {{ row.type_label || enumLabel(CHANNEL_TYPE, row.channel_type) }}
            </el-tag>
            <span class="cell-subtext">{{ row.enable_ad === 0 ? '关闭' : '投放' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="定时触发" width="104" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.schedule_time">{{ row.schedule_time }}</span>
            <!-- C7：只写「默认」看不出实际触发时刻，排障时必须在列表上就能读到 05:00 -->
            <span v-else class="text-muted">默认 {{ DEFAULT_CRON_LABEL }}</span>
          </template>
        </el-table-column>
        <!-- UI 评审（2026-11-19）：段间静音 + 段间 BGM 合并为音频策略，保留两项信息并让创建时间可见 -->
        <el-table-column label="静音 / BGM" width="132" show-overflow-tooltip>
          <template #default="{ row }">
            <span>{{ audioSummary(row) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="76">
          <template #default="{ row }">
            <!-- active-value/inactive-value 必须匹配后端整数 0/1，否则 el-switch 用 === 比较始终判定为 inactive -->
            <el-switch
              :model-value="row.is_active"
              :active-value="1"
              :inactive-value="0"
              :loading="togglePendingIds.has(row.id)"
              :disabled="!canOperate || togglePendingIds.has(row.id)"
              @change="(val) => handleToggle(row, val)"
            />
          </template>
        </el-table-column>
        <el-table-column label="展示排序" width="86" align="center">
          <template #default="{ row }">{{ row.display_order ?? 0 }}</template>
        </el-table-column>
        <el-table-column v-if="!compactTable" label="回溯(天)" width="88" align="center" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.material_lookback_days != null">{{ row.material_lookback_days }}</span>
            <span v-else class="text-muted">继承动态</span>
          </template>
        </el-table-column>
        <el-table-column v-if="!compactTable" label="创建时间" width="170">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <!-- T00894：操作列右侧冻结，横向滚动时保持可见 -->
        <el-table-column v-if="canOperate" label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <div class="row-actions">
              <IconButton size="small" :icon="Edit" label="编辑" desc="编辑该频道" inline-text="编辑" @click="openEdit(row)" />
              <IconButton size="small" type="danger" :loading="deletingIds.has(row.id)" :icon="Delete" label="删除" desc="删除该频道" inline-text="删除" @click="handleDelete(row)" />
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty
            v-if="!listError"
            :description="keyword.trim() || statusFilter !== 'all' ? '没有匹配的频道，试试清空搜索或切换状态' : '暂无频道，点击右上角「新增频道」创建'"
            :image-size="90"
          />
        </template>
      </el-table>
      <div v-if="!listError && filteredList.length" class="list-footer">
        <span class="list-total">共 {{ filteredList.length }} 个频道</span>
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :page-sizes="PAGE_SIZE_OPTIONS"
          :total="filteredList.length"
          layout="sizes, prev, pager, next"
          background
          @size-change="page = 1"
        />
      </div>
    </el-card>

    <!-- 新增/编辑弹窗：复用同一 Dialog，通过 editing 标志区分 -->
    <el-dialog
      v-model="dialogVisible"
      :title="editing ? '编辑频道' : '新增频道'"
      width="720px"
      :close-on-click-modal="false"
      :before-close="onBeforeDialogClose"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <!-- C24：恢复草稿必须看得见——否则表单显示的值和库里不一致，用户没有任何线索
             知道这些改动来自上次未保存的编辑，也不知道保存前不会生效。 -->
        <el-alert
          v-if="draftRestored"
          class="draft-restored"
          type="warning"
          show-icon
          :closable="false"
        >
          <template #title>
            已恢复上次未保存的修改，保存后才会写入服务器。
            <el-button link type="primary" size="small" @click="discardDraft">放弃草稿，载入服务器值</el-button>
          </template>
        </el-alert>
        <!-- T00732 布局重构：高频核心字段前置「基础信息」，低频高级字段按语义拆入
             「采集与选题 / 提示词与合规 / 音频与 BGM」三个页签，消除单页长滚动；
             所有字段、校验与提交逻辑保持不变，仅重排分组 -->
        <el-tabs v-model="activeTab" class="edit-tabs">
          <el-tab-pane label="基础信息" name="basic">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入频道名称" />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="2" placeholder="频道描述（选填）" />
        </el-form-item>
        <el-form-item label="频道类型">
          <el-select v-model="form.channel_type" style="width: 200px">
            <el-option v-for="o in channelTypeOptions" :key="o.value" :label="o.label" :value="o.value" />
          </el-select>
          <span class="form-tip">课程/有声读物走章节列表 + 学习进度 UI，并自动展示合规提示</span>
        </el-form-item>
        <el-form-item label="类型标签">
          <el-input v-model="form.type_label" placeholder="如：课程 / 有声读物（冗余中文标签，留空用默认映射）" style="width: 320px" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.is_active" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="展示排序">
          <el-input-number
            v-model="form.display_order"
            :min="0"
            :step="1"
            controls-position="right"
            style="width: 160px"
          />
          <span class="form-tip">数值越小越靠前（小程序/首页 tab 顺序），默认 0</span>
        </el-form-item>
        <el-form-item label="封面图">
          <div class="cover-editor">
            <!-- 已选封面预览：3:4 移动端比例缩略图，加载失败给占位 -->
            <el-image
              v-if="form.cover_url"
              class="cover-preview"
              :src="assetPreviewUrl(form.cover_url)"
              fit="cover"
            >
              <template #error>
                <div class="cover-preview cover-preview-empty">加载失败</div>
              </template>
            </el-image>
            <div v-else class="cover-preview cover-preview-empty">无封面</div>
            <div class="cover-fields">
              <el-input v-model="form.cover_url" placeholder="封面图 URL（留空用类型默认封面）" style="width: 360px" />
              <IconButton :icon="View" style="margin-left: 8px" label="选择预制封面" desc="打开预制封面选择弹窗" @click="openCoverPicker" />
              <div class="form-tip">
                预制封面为各频道主题专属插画（3:4，移动端适配），点击缩略图即可套用
              </div>
            </div>
          </div>
        </el-form-item>
        <!-- T00730 频道图标：上传 / AI 生成 → 预览 → 确认使用 -->
        <el-form-item label="频道图标">
          <div class="icon-editor">
            <el-image
              v-if="form.icon_url && !iconPreviewBroken"
              class="icon-preview"
              :src="assetPreviewUrl(form.icon_url)"
              fit="cover"
              @load="onIconPreviewLoad"
              @error="iconPreviewBroken = true"
            >
              <template #error>
                <div class="icon-preview icon-preview-empty">加载失败</div>
              </template>
            </el-image>
            <div v-else-if="form.icon_url" class="icon-preview icon-preview-empty icon-preview-broken" title="当前图标文件异常（小于 32×32），请重新上传或使用 AI 生成">
              <span>图标异常</span>
              <span class="icon-preview-note">&lt;32×32</span>
            </div>
            <div v-else class="icon-preview icon-preview-empty">
              <span>无图标</span>
              <span v-if="!editing" class="icon-preview-note">保存后配置</span>
            </div>
            <div class="icon-actions">
              <el-upload
                :show-file-list="false"
                accept=".png,.jpg,.jpeg,.webp"
                :http-request="doUploadIcon"
              >
                <IconButton size="small" :loading="iconUploading" :disabled="!editing" :icon="Plus" label="上传图标" inline-text="上传" desc="上传频道图标（PNG/JPG/WebP）" />
              </el-upload>
              <div class="ai-gen-row">
                <el-input
                  v-model="iconPrompt"
                  size="small"
                  placeholder="主题关键词，如：番茄计时器"
                  style="width: 190px"
                  :disabled="!editing"
                />
                <IconButton
                  size="small"
                  type="primary"
                  plain
                  :loading="iconGenerating"
                  :disabled="!editing || !iconPrompt"
                  :icon="Refresh"
                  label="AI 生成"
                  inline-text="AI 生成"
                  desc="调用 AI 生成频道图标"
                  @click="onGenerateIcon"
                />
              </div>
              <!-- 异常提示优先展示，避免被下方的长说明挤出折叠线 -->
              <span v-if="iconPreviewBroken" class="form-tip form-tip--warning">
                当前图标文件异常（小于 32×32），请重新上传或使用 AI 生成
              </span>
              <span class="form-tip">
                {{ editing
                  ? 'PNG/JPG/WebP ≤2MB；AI 生成为圆角方形图标，生成后自动设为频道图标（可再次生成替换）'
                  : 'PNG/JPG/WebP ≤2MB；新频道保存后才能上传或 AI 生成图标' }}
              </span>
            </div>
          </div>
        </el-form-item>
          </el-tab-pane>
          <el-tab-pane label="采集与选题" name="collect">
        <el-form-item label="定时触发">
          <el-input v-model="form.schedule_time" placeholder="HH:MM:SS 或 HH:MM（如 04:00:00 / 4:00），留空使用全局默认" style="width: 280px" />
          <span class="form-tip">为空则使用全局 cron（{{ DEFAULT_CRON_LABEL }}）触发</span>
        </el-form-item>
        <el-form-item label="素材回溯">
          <div class="lookback-wrap">
            <el-checkbox v-model="form.lookbackEnabled">自定义素材回溯天数</el-checkbox>
            <el-input-number
              v-model="form.material_lookback_days"
              :min="1"
              :max="90"
              :step="1"
              :disabled="!form.lookbackEnabled"
              controls-position="right"
              style="width: 160px"
            />
            <el-tooltip
              content="当天 pending 素材不足时，系统自动将选材时间范围放宽到最近 N 天。不勾选则继承系统动态回溯（按频道近 7 天入库频率 3/7/14 天），避免短节目依赖 BGM 补足。"
              placement="top"
              :fallback-placements="['bottom', 'left', 'right']"
            >
              <span class="form-tip" style="cursor: help">范围 1-90 天，留空继承动态</span>
            </el-tooltip>
          </div>
        </el-form-item>
        <el-form-item label="选题策略">
          <el-select v-model="form.selection_strategy" clearable style="width: 240px">
            <el-option label="按热度（默认）" value="heat" />
            <el-option label="按文档章节顺序" value="outline" />
            <el-option label="手动指定素材" value="manual" />
          </el-select>
          <span class="form-tip">课程频道建议选「按文档章节顺序」；手动需配合下方素材 ID</span>
        </el-form-item>
        <el-form-item v-if="form.selection_strategy === 'manual'" label="素材 ID">
          <el-input v-model="form.manual_material_ids_text" placeholder="逗号分隔的素材 ID，如：12,13,14" style="width: 320px" />
          <span class="form-tip">仅「手动指定素材」时生效，按列表顺序选题</span>
        </el-form-item>
        <!-- 数据源配置区：RSS 源白名单 + 关键词过滤 -->
        <el-divider content-position="left">
          <span>数据源配置</span>
          <!-- AI 推荐：仅编辑模式可用，与 BGM 推荐按钮风格保持一致 -->
          <IconButton
            v-if="editing"
            type="primary"
            link
            :loading="recommendingSources"
            :icon="Refresh"
            label="AI 推荐"
            desc="调用 AI 推荐 RSS 源与关键词"
            @click="handleRecommendSources"
            style="margin-left: 12px"
          />
        </el-divider>
        <el-form-item label="RSS 源">
          <el-select
            v-model="form.rss_sources"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :disabled="bookPoolOn"
            placeholder="留空使用全部源（全局模式）"
            style="width: 100%"
          >
            <el-option
              v-for="src in rssSourcesList"
              :key="src.name"
              :label="`${src.name}（${src.category_hint}）`"
              :value="src.name"
            />
          </el-select>
          <span class="form-tip">
            选择频道专属 RSS 源，仅采集选中源的数据；留空使用全部源
            <template v-if="bookPoolOn">（讲书稿模式下书源已停用）</template>
          </span>
        </el-form-item>
        <el-form-item v-if="form.channel_type === 'audiobook'" label="书籍 RSS 源">
          <el-select
            v-model="form.book_rss_sources"
            multiple
            filterable
            collapse-tags
            collapse-tags-tooltip
            :disabled="bookPoolOn"
            placeholder="留空使用全部书籍源（book_rss.yaml）"
            style="width: 100%"
          >
            <el-option
              v-for="src in bookRssSourcesList"
              :key="src.name"
              :label="`${src.name}（${src.category_hint}）`"
              :value="src.name"
            />
          </el-select>
          <span class="form-tip"
            >有声读物专属：从 book_rss.yaml 预制书籍源中选择；爬虫仅对 audiobook 频道加载这些源</span
          >
        </el-form-item>
        <el-form-item label="关键词过滤">
          <el-input
            v-model="form.keywords"
            type="textarea"
            :rows="2"
            placeholder="逗号分隔，如：游戏,主机,PS5,Xbox,任天堂。留空表示不过滤"
          />
          <span class="form-tip">标题包含任一关键词的素材才会入库，在正文提取前过滤以节省网络请求</span>
          <!-- AI 推荐理由：展示 LLM 的选择依据，增强可解释性，复用通用 recommend-reason 类 -->
          <div v-if="sourcesRecommendReason" class="recommend-reason">
            AI 推荐理由：{{ sourcesRecommendReason }}
          </div>
        </el-form-item>
        <!-- T00656 讲书稿模式：开启后忽略频道书源，改从素材池按序逐日取书（书源灰显保留） -->
        <el-form-item label="讲书稿模式">
          <div class="book-pool-switch-row">
            <el-switch
              v-model="bookPoolOn"
              :disabled="!editing"
              :loading="bookPoolLoading"
              @change="onToggleBookPool"
            />
            <span class="form-tip">
              {{ bookPoolOn
                ? '已开启：内容来自「讲书稿素材池」（按书单顺序逐日取书），上方书源已停用（灰显）'
                : '开启后忽略频道书源，改按「讲书稿素材池」的顺序逐日取书生成讲书稿' }}
            </span>
          </div>
          <el-link
            v-if="bookPoolOn"
            type="primary"
            class="book-pool-link"
            @click="poolDialogVisible = true"
          >讲书稿素材池（书单 / 排序 / 进度）</el-link>
          <span v-if="!editing" class="form-tip">（新频道请先保存，再配置讲书稿模式与素材池）</span>
        </el-form-item>
          </el-tab-pane>
          <el-tab-pane label="提示词与合规" name="prompts">
        <!-- 新增频道时可选 AI 自动生成提示词 -->
        <el-form-item v-if="!editing" label="AI 生成">
          <el-checkbox v-model="form.auto_generate_prompts">创建后自动调用 AI 生成提示词</el-checkbox>
        </el-form-item>
        <!-- 提示词区：折叠面板，减少视觉负担 -->
        <el-divider content-position="left">
          <span>频道提示词</span>
          <IconButton
            v-if="editing"
            type="primary"
            link
            :loading="generating"
            :icon="Refresh"
            label="AI 重新生成"
            desc="调用 AI 重新生成频道提示词"
            @click="handleGeneratePrompts"
            style="margin-left: 12px"
          />
        </el-divider>
        <el-collapse v-model="promptCollapse">
          <el-collapse-item title="开场白（intro）" name="intro">
            <el-input v-model="form.intro_prompt" type="textarea" :rows="3" placeholder="留空使用默认开场白" />
          </el-collapse-item>
          <el-collapse-item title="结尾（outro）" name="outro">
            <el-input v-model="form.outro_prompt" type="textarea" :rows="3" placeholder="留空使用默认结尾" />
          </el-collapse-item>
          <el-collapse-item title="敏感词约束（constraint）" name="constraint">
            <el-input v-model="form.constraint_prompt" type="textarea" :rows="3" placeholder="留空使用默认约束" />
          </el-collapse-item>
          <el-collapse-item title="改写模板（template）" name="template">
            <el-input v-model="form.rewrite_template" type="textarea" :rows="8" placeholder="留空使用默认 rewrite.txt 模板" />
          </el-collapse-item>
          <el-collapse-item title="全网搜索提示词（search）" name="search">
            <el-input v-model="form.search_prompt" type="textarea" :rows="8" placeholder="留空表示仅依赖 RSS 采集；AI 生成后可编辑" />
          </el-collapse-item>
        </el-collapse>
        <el-form-item label="投放广告">
          <el-switch v-model="form.enable_ad" :active-value="1" :inactive-value="0" />
          <span class="form-tip">课程/资料频道建议关闭，避免 AI 生成内容插播广告</span>
        </el-form-item>
        <el-form-item label="风险提示">
          <el-select v-model="form.disclaimer_level" style="width: 220px">
            <el-option label="无（资讯）" value="none" />
            <el-option label="普通" value="normal" />
            <el-option label="强提示（课程/资料）" value="strong" />
          </el-select>
          <span class="form-tip">课程/资料类须显式「强提示」：AI 生成内容不构成专业建议</span>
        </el-form-item>
          </el-tab-pane>
          <el-tab-pane label="音频与 BGM" name="audio">
        <!-- BGM 设置区：选择预制/上传自定义/AI推荐/试听 -->
        <el-form-item label="BGM 文件">
          <div class="bgm-controls">
            <!-- 下拉选择：预制 + 自定义 BGM 列表 -->
            <el-select
              v-model="form.bgm_path"
              placeholder="选择 BGM（留空使用全局配置）"
              clearable
              filterable
              style="width: 320px"
              @change="handleBgmChange"
            >
              <el-option-group label="预制">
                <el-option
                  v-for="b in presetBgmList"
                  :key="b.path"
                  :label="`${b.name} (${b.size_kb}KB)`"
                  :value="b.path"
                />
              </el-option-group>
              <el-option-group label="自定义">
                <el-option
                  v-for="b in customBgmList"
                  :key="b.path"
                  :label="`${b.name} (${b.size_kb}KB)`"
                  :value="b.path"
                />
              </el-option-group>
            </el-select>
            <!-- 试听按钮：选了 BGM 后才显示，用原生 audio 避免组件库依赖 -->
            <IconButton
              v-if="form.bgm_path"
              :icon="VideoPlay"
              label="试听"
              desc="试听当前选中的 BGM"
              @click="handlePreviewBgm"
            />
            <!-- AI 推荐：仅编辑模式可用，调用 LLM 根据频道定位推荐 -->
            <IconButton
              v-if="editing"
              type="primary"
              link
              :loading="recommendingBgm"
              :icon="Refresh"
              label="AI 推荐"
              desc="调用 AI 推荐合适的 BGM"
              @click="handleRecommendBgm"
            />
            <!-- 上传自定义 BGM -->
            <el-upload
              :show-file-list="false"
              :before-upload="handleBgmBeforeUpload"
              :http-request="handleBgmUpload"
              accept=".mp3,.wav,.m4a,.aac,.ogg"
            >
              <IconButton :icon="Plus" :loading="uploadingBgm" :label="uploadingBgm ? `上传中 ${uploadProgress}%` : '上传 BGM'" desc="上传自定义 BGM 文件" />
            </el-upload>
          </div>
          <!-- 试听播放器：选中 BGM 时显示，原生 controls 避免组件耦合 -->
          <audio
            v-if="form.bgm_path && showAudioPlayer"
            ref="audioPlayerRef"
            :src="bgmPreviewUrl"
            controls
            style="margin-top: 8px; width: 100%"
          />
          <!-- AI 推荐理由：展示 LLM 的选择依据，增强可解释性 -->
          <div v-if="bgmRecommendReason" class="recommend-reason">
            AI 推荐理由：{{ bgmRecommendReason }}
          </div>
        </el-form-item>
        <el-form-item label="BGM 音量">
          <el-slider
            v-model="form.bgm_volume"
            :min="0"
            :max="1"
            :step="0.05"
            style="width: 280px"
          />
          <span class="form-tip">留空/0.15 为默认，TTS 播报期间垫底音量</span>
        </el-form-item>
        <!-- 音频节奏区：段间静音 + 思考问题开关 -->
        <el-form-item label="段间静音">
          <div class="gap-controls">
            <el-checkbox
              v-model="form.inherit_segment_gap"
              style="margin-right: 12px"
            >
              继承全局（AI 服务页设置）
            </el-checkbox>
            <el-slider
              v-model="form.segment_gap_sec"
              :min="0"
              :max="3"
              :step="0.1"
              :disabled="form.inherit_segment_gap"
              style="width: 240px"
            />
          </div>
          <span class="form-tip">TTS 段落之间的停顿时长（秒），BGM 在此时段自然浮现；勾选继承后回退到 AI 服务页的全局段间静音</span>
        </el-form-item>
        <el-form-item label="段间 BGM">
          <div class="gap-controls">
            <el-checkbox
              v-model="form.inherit_bgm_gap"
              style="margin-right: 12px"
            >
              继承全局
            </el-checkbox>
            <el-select
              v-model="form.bgm_gap_mode"
              :disabled="form.inherit_bgm_gap"
              style="width: 260px"
            >
              <el-option label="连续衔接（推荐，切换丝滑）" value="continuous" />
              <el-option label="真实静音（段间停顿可感知）" value="silence" />
              <el-option label="BGM 桥接（旧版）" value="bridge" />
            </el-select>
          </div>
          <span class="form-tip">段间处理方式：连续衔接=段间交叉淡化无空档且 BGM 全程连续；真实静音=段间停顿可感知；BGM 桥接=旧版 BGM 铺满</span>
        </el-form-item>
        <el-form-item label="最短时长（秒）">
          <div class="gap-controls">
            <el-checkbox v-model="form.minDurationEnabled" style="margin-right: 12px">
              自定义最短时长
            </el-checkbox>
            <!-- 按勾选状态挂载：Element Plus 从 disabled 切回可用后会在内部输入框残留
                 aria-disabled=true（实际可编辑），读屏与自动化都会把它当成禁用 -->
            <el-input-number
              v-if="form.minDurationEnabled"
              v-model="form.min_duration_sec"
              :min="180"
              :max="1800"
              :step="30"
              controls-position="right"
              style="width: 160px"
            />
          </div>
          <span class="form-tip">
            范围 180-1800 秒；留空/取消勾选 = 按频道类型动态默认（有声读物 1800 秒，其余沿用全局目标时长）。
            配置后驱动自动扩稿与拼接下限
          </span>
        </el-form-item>
        <el-form-item label="结尾思考">
          <el-switch
            v-model="form.enable_thinking_question"
            :active-value="1"
            :inactive-value="0"
          />
          <span class="form-tip">开启后每段新闻末尾自动追加引发思考的问题</span>
        </el-form-item>
          </el-tab-pane>
        </el-tabs>
      </el-form>
      <template #footer>
        <!-- C18（FR-UX-704）：AI 推荐项即时落库，页脚把这件事直说，避免「取消=全部放弃」的错觉 -->
        <span v-if="immediateSaved.length" class="immediate-saved-tip" data-guide="channel-immediate-saved">
          已即时生效：{{ immediateSaved.join('、') }}
        </span>
        <IconButton :icon="Close" label="取消" desc="关闭弹窗；编辑态会保留本地草稿，已即时生效的 AI 推荐不会被撤销" inline-text="取消" @click="onCancelDialog" />
        <IconButton type="primary" :loading="submitting" :icon="Check" label="确认" desc="保存频道配置" :inline-text="editing ? '保存' : '创建'" @click="handleSubmit" />
      </template>

      <!-- T00656：讲书稿素材池弹窗（与「讲书稿素材池」页面映射同一组件与数据） -->
      <el-dialog
        v-model="poolDialogVisible"
        title="讲书稿素材池"
        width="900px"
        append-to-body
        destroy-on-close
      >
        <BookPoolPanel v-if="poolDialogVisible && form.id" :channel-id="form.id" />
      </el-dialog>
    </el-dialog>

    <!-- T00731：预制封面选择弹窗（缩略图网格，点击即套用到「封面图」） -->
    <el-dialog
      v-model="coverPickerVisible"
      title="选择预制封面"
      width="760px"
      append-to-body
      destroy-on-close
    >
      <div v-loading="coverPresetsLoading" class="cover-picker">
        <div v-if="!coverPresetsLoading && coverPresets.length === 0" class="cover-picker-empty">
          服务端暂无预制封面（channel_assets 目录为空）
        </div>
        <div
          v-for="p in coverPresets"
          :key="p.channel_id"
          class="cover-picker-item"
          :class="{ active: form.cover_url === p.url }"
          @click="applyCoverPreset(p)"
        >
          <img class="cover-picker-thumb" :src="coverPreviewUrl(p)" :alt="p.name" loading="lazy" />
          <div class="cover-picker-name">#{{ p.channel_id }} {{ p.name }}</div>
          <div class="cover-picker-meta">{{ p.size_kb }} KB</div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup>
defineOptions({ name: 'ChannelManagement' })
import { ref, reactive, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { ElMessage, ElMessageBox } from '../../utils/message'
import { Plus, VideoPlay, Edit, Delete, View, Refresh, Close, Check, Search } from '@element-plus/icons-vue'
import BookPoolPanel from './BookPoolPanel.vue'
import ListLoadError from '../../components/ListLoadError.vue'
import { getScriptMode, setScriptMode } from '../../api/bookPool'
import { uploadChannelIcon, generateChannelIcon, listCoverPresets } from '../../api/channels'
import {
  listChannels, createChannel, updateChannel, deleteChannel, deleteChannelPreview, generateChannelPrompts,
  listBgmFiles, uploadBgmFile, recommendChannelBgm, listRssSources, listBookRssSources, recommendChannelSources,
} from '../../api/channels'
import { formatTime } from '../../utils/format'
import { dangerConfirm } from '../../utils/dangerConfirm'
import { withAppPrefix } from '../../utils/appPath'
import { CHANNEL_TYPE, enumLabel, enumTagType, enumOptions } from '../../constants/enums'
import { DEFAULT_CRON_LABEL } from '../../constants/schedule'

const channelTypeOptions = enumOptions(CHANNEL_TYPE)
// 列表把两个音频字段合并展示：值保持短标签，完整含义在列标题与编辑弹窗里
const BGM_GAP_LABELS = { continuous: '连续衔接', bridge: '桥接', silence: '真实静音' }
function audioSummary(row) {
  const gap = row.segment_gap_sec !== null && row.segment_gap_sec !== undefined
    ? `${row.segment_gap_sec}s`
    : '继承'
  const bgm = BGM_GAP_LABELS[row.bgm_gap_mode] || '继承'
  return `${gap} / ${bgm}`
}
// 角色控制：直接读 localStorage，operator 隐藏增删改操作
const role = localStorage.getItem('admin_role') || ''
const canOperate = role === 'admin'

const list = ref([])
const loading = ref(false)
// 列表本地检索/过滤/分页：当前真实数据 14 条，不依赖后端新增 query 参数，
// 频道增长后仍能把表格控制在可读范围；排序与业务字段保持不变。
const keyword = ref('')
const statusFilter = ref('all')
const page = ref(1)
// NFR-UX-03：分页必须可选档位且全部 ≤ 100；默认 10 条，保持真实 14 条时两页。
const PAGE_SIZE_OPTIONS = [10, 20, 50]
const pageSize = ref(PAGE_SIZE_OPTIONS[0])
// 1280 桌面内容区约 987px：el-table 按列声明的 width 计算总宽，单纯 CSS 隐藏列仍会撑出滚动条，
// 因此按视口条件直接卸载「回溯/创建时间」两列，1440 及以上保持 10 列完整展示。
const compactTable = ref(false)
let compactQuery = null
const syncCompactTable = (event) => {
  compactTable.value = event.matches
}
const filteredList = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  return list.value.filter((row) => {
    const statusOk = statusFilter.value === 'all'
      || (statusFilter.value === 'active' ? row.is_active === 1 : row.is_active === 0)
    if (!statusOk) return false
    if (!q) return true
    return [row.name, row.description, row.type_label, row.channel_type]
      .some((value) => String(value || '').toLowerCase().includes(q))
  })
})
const pagedList = computed(() => {
  const start = (page.value - 1) * pageSize.value
  return filteredList.value.slice(start, start + pageSize.value)
})
watch([keyword, statusFilter], () => {
  page.value = 1
})
watch(filteredList, () => {
  const maxPage = Math.max(1, Math.ceil(filteredList.value.length / pageSize.value))
  if (page.value > maxPage) page.value = maxPage
})
// T02496（FR-UX-302）：非空即「这次请求没成功」，页面据此显示错误态而非空态
const listError = ref('')
const retryingList = ref(false)
const dialogVisible = ref(false)
const editing = ref(false)
// C24：当前编辑的那一行（「放弃草稿」据此重新载入服务器值），以及草稿是否真的被套用
const editingRow = ref(null)
const draftRestored = ref(false)
const submitting = ref(false)
const generating = ref(false)
const formRef = ref()
// T00732 编辑弹窗页签：默认落在「基础信息」（唯一必填项 name 所在页签）
const activeTab = ref('basic')

// 行级删除按钮 loading（P1-2.2 防重复点击）
const deletingIds = ref(new Set())
// 行级启用开关 pending：请求期间禁用该行，避免 1→0→1 两个请求的响应顺序互相覆盖。
const togglePendingIds = ref(new Set())

// 提示词折叠面板默认展开第一项
const promptCollapse = ref(['intro'])

// ===== BGM 相关状态 =====
// BGM 文件列表（从后端加载），分预制/自定义两组展示
const bgmList = ref([])
const presetBgmList = computed(() => bgmList.value.filter((b) => b.category === '预制'))
const customBgmList = computed(() => bgmList.value.filter((b) => b.category === '自定义'))
// 试听播放器显隐 + URL
const showAudioPlayer = ref(false)
const audioPlayerRef = ref(null)
// AI 推荐 BGM loading
const recommendingBgm = ref(false)
// AI 推荐理由（展示 LLM 选择依据）
const bgmRecommendReason = ref('')

// C18（FR-UX-704）：「AI 推荐 BGM」「AI 推荐 RSS 源与关键词」是**点一下就落库**的按钮
// （即时保存是有意为之——防止用户忘点「确认」导致配置丢失），但底部「取消」写着「放弃修改」，
// 两者互相矛盾：用户点取消后配置其实已经生效。保留即时保存，把「已生效」变成可见事实：
// 记下即时落库的项，取消时如实告知，措辞不再承诺"全部放弃"。
const immediateSaved = ref([])
function markImmediateSaved(label) {
  if (!immediateSaved.value.includes(label)) immediateSaved.value.push(label)
}
// 上传 BGM 状态
const uploadingBgm = ref(false)
const uploadProgress = ref(0)

// RSS 源列表（从 rss.yaml 加载，供频道配置选择）
const rssSourcesList = ref([])
// 书籍 RSS 预制源列表（从 book_rss.yaml 加载，仅 audiobook 频道选择）
const bookRssSourcesList = ref([])
// AI 推荐 RSS 源 + 关键词 loading
const recommendingSources = ref(false)
// AI 推荐理由（展示 LLM 选择依据）
const sourcesRecommendReason = ref('')

const form = reactive({
  id: null,
  name: '',
  description: '',
  is_active: 1,
  // 展示排序权重：数值越小越靠前（对应小程序/首页 tab 顺序），默认 0
  display_order: 0,
  schedule_time: '',
  intro_prompt: '',
  outro_prompt: '',
  constraint_prompt: '',
  rewrite_template: '',
  search_prompt: '',
  auto_generate_prompts: false,
  // BGM 字段：bgm_path 为相对 data/bgm/ 的路径，空表示用全局配置
  bgm_path: null,
  // bgm_volume 为 null 时后端使用全局 BGM_VOLUME
  bgm_volume: 0.15,
  // 段间静音时长（秒），null 时后端使用全局 SEGMENT_GAP_SEC
  segment_gap_sec: 0.5,
  // 是否继承全局段间静音（AI 服务页配置）：勾选时提交 null，让该频道回退到全局值，
  // 否则频道始终使用自身 segment_gap_sec，会完全遮蔽 AI 服务页的全局设置
  inherit_segment_gap: false,
  // 段间 BGM 模式：'continuous'=连续衔接（默认，交叉淡化无空档 + BGM 全程连续），
  // 'silence'=真实静音（段间停顿可感知），'bridge'=BGM 桥接（旧版）
  bgm_gap_mode: 'continuous',
  // 是否继承全局段间 BGM 模式（settings.BGM_GAP_MODE）：勾选时提交 null，回退全局
  inherit_bgm_gap: true,
  // 是否在每段新闻末尾追加思考问题（1=开启，0=关闭）
  enable_thinking_question: 1,
  // 频道专属 RSS 源（数组，空数组表示使用全部源）
  rss_sources: [],
  // 频道专属书籍 RSS 源（数组，仅 audiobook 频道；空数组表示使用 book_rss.yaml 全部源）
  book_rss_sources: [],
  // 频道关键词过滤（逗号分隔字符串，空表示不过滤）
  keywords: '',
  // 素材周期回溯天数：null（配合 lookbackEnabled=false）表示继承系统动态回溯；
  // 勾选自定义后由 el-input-number 写入 1-90，提交时透传给后端 material_lookback_days
  material_lookback_days: null,
  lookbackEnabled: false,
  // 频道级最短时长（秒）：null（配合 minDurationEnabled=false）表示按频道类型动态默认；
  // 勾选自定义后由 el-input-number 写入 180-1800，提交时透传给后端 min_duration_sec
  min_duration_sec: null,
  minDurationEnabled: false,
  // ===== 扩展 / 学习频道字段（多频道适配 M2 / 业务范围扩展 MVP） =====
  // 频道类型：news(默认)/course/audiobook，驱动小程序皮肤与课程链路
  channel_type: 'news',
  // 类型中文标签（冗余存储，留空则用前端默认映射）
  type_label: '',
  // 选题策略：heat(默认)/outline(按文档章节)/manual(手动)，课程频道用 outline
  selection_strategy: '',
  // manual 选题策略的素材 ID 列表（逗号分隔文本，提交时序列化为 JSON 数组）
  manual_material_ids_text: '',
  // 是否投放广告：1=投放(默认)/0=关闭（课程/资料频道设 0 实现零广告）
  enable_ad: 1,
  // 风险提示等级：none(默认)/normal/strong，课程/资料类须 strong
  disclaimer_level: 'none',
  // 频道封面图 URL，留空用类型默认封面
  cover_url: '',
})

const rules = {
  name: [{ required: true, message: '请输入频道名称', trigger: 'blur' }],
}

// BGM 试听 URL：后端 /bgm 静态目录（无需鉴权），但必须与图标/封面走同一条前缀约定。
// C37（FR-UX-704）：此前拼裸 `/bgm/${path}`——dev 由 Vite 接管 5181，没有 /bgm 代理条目 ⇒ 404；
// 生产经 Funnel 只路由 /news/*，裸路径同样 404。表现为「试听按钮点了没声音」，
// 而 BGM 配置本身保存正常，运营以为是文件坏了。预制封面处（T00730）已修过同类问题并注明原因，BGM 漏改。
const bgmPreviewUrl = computed(() => {
  if (!form.bgm_path) return ''
  return assetPreviewUrl(`/bgm/${form.bgm_path}`)
})

async function loadList() {
  loading.value = true
  try {
    const data = await listChannels(false)
    // 兼容后端返回数组或 { list } 两种结构
    list.value = Array.isArray(data) ? data : (data.list || [])
    listError.value = ''
  } catch (e) {
    // C5：此前只有 try/finally，请求失败时 list 保持为空 → 页面显示「暂无频道」，
    // 与「真的一个频道都没有」无法区分。失败进入错误态并保留上一次的列表。
    listError.value = e?.message || '频道列表加载失败'
  } finally {
    loading.value = false
  }
}

// 错误态里的「重试」：成功后错误提示自动消失
async function retryLoadList() {
  retryingList.value = true
  try {
    await loadList()
  } finally {
    retryingList.value = false
  }
}

async function loadBgmList() {
  try {
    const data = await listBgmFiles()
    bgmList.value = data.list || []
  } catch {
    bgmList.value = []
  }
}

async function loadRssSources() {
  try {
    const data = await listRssSources()
    rssSourcesList.value = data.sources || []
  } catch {
    rssSourcesList.value = []
  }
}

async function loadBookRssSources() {
  try {
    const data = await listBookRssSources()
    bookRssSourcesList.value = data.sources || []
  } catch {
    bookRssSourcesList.value = []
  }
}

function resetForm() {
  form.id = null
  form.name = ''
  form.description = ''
  form.is_active = 1
  form.display_order = 0
  form.schedule_time = ''
  form.intro_prompt = ''
  form.outro_prompt = ''
  form.constraint_prompt = ''
  form.rewrite_template = ''
  form.search_prompt = ''
  form.auto_generate_prompts = false
  form.bgm_path = null
  form.bgm_volume = 0.15
  form.segment_gap_sec = 0.5
  form.inherit_segment_gap = false
  form.bgm_gap_mode = 'continuous'
  form.inherit_bgm_gap = true
  form.enable_thinking_question = 1
  form.rss_sources = []
  // C16：这两个字段此前**不在 resetForm 里**，于是编辑过「有声读物」频道 A 之后点
  // 「新增频道」，A 的书籍 RSS 源与图标会被静默带进新频道并提交（图标连预览都显示 A 的）。
  // icon_url 尤其隐蔽：它不在 form 的初始声明里，只在打开编辑时被动态写入，
  // 所以从不复位——声明里缺一个字段，resetForm 就得自己认账。
  form.book_rss_sources = []
  form.icon_url = ''
  iconPreviewBroken.value = false
  iconPrompt.value = ''
  form.keywords = ''
  // 素材回溯：默认不勾选自定义，material_lookback_days 置 null 表示继承动态回溯
  form.material_lookback_days = null
  form.lookbackEnabled = false
  // 最短时长：默认不勾选自定义，null 表示按频道类型动态默认
  form.min_duration_sec = null
  form.minDurationEnabled = false
  // 扩展 / 学习频道字段重置为默认
  form.channel_type = 'news'
  form.type_label = ''
  form.selection_strategy = ''
  form.manual_material_ids_text = ''
  form.enable_ad = 1
  form.disclaimer_level = 'none'
  form.cover_url = ''
  promptCollapse.value = ['intro']
  activeTab.value = 'basic'
  showAudioPlayer.value = false
  bgmRecommendReason.value = ''
  sourcesRecommendReason.value = ''
}

function openCreate() {
  editing.value = false
  editingRow.value = null
  draftRestored.value = false
  resetForm()
  loadBgmList()
  loadRssSources()
  loadBookRssSources()
  // C18（FR-UX-704）：每次开弹窗重新计「已即时生效」清单，避免把上一频道的推荐项带过来
  immediateSaved.value = []
  dialogVisible.value = true
}

// ===== T00730 频道图标（上传 / AI 生成） =====
const iconUploading = ref(false)
const iconGenerating = ref(false)
const iconPrompt = ref('')
// 真实数据里存在 1×1 占位图标：加载成功但视觉为空白，必须显式提示文件异常而不是静默空白
const iconPreviewBroken = ref(false)

function onIconPreviewLoad(e) {
  const img = e?.target
  if (!img) return
  if ((img.naturalWidth || 0) < 32 || (img.naturalHeight || 0) < 32) {
    iconPreviewBroken.value = true
  }
}

// ===== T00731 预制封面选择 =====
const coverPickerVisible = ref(false)
const coverPresetsLoading = ref(false)
const coverPresets = ref([])

/** 打开预制封面弹窗：首次打开时拉取列表，已缓存则直接复用 */
async function openCoverPicker() {
  coverPickerVisible.value = true
  if (coverPresets.value.length > 0) return
  coverPresetsLoading.value = true
  try {
    coverPresets.value = (await listCoverPresets()) || []
  } catch (e) {
    // 错误提示由拦截器统一处理
    coverPresets.value = []
  } finally {
    coverPresetsLoading.value = false
  }
}

/**
 * /channel-assets 静态资源预览 URL（T00730 修复「预制封面预览不显示」）：
 * 前缀统一由 utils/appPath 提供（与 axios baseURL 同一来源，T02633）。
 * 生产经 Tailscale Funnel 只路由 /news/*，裸 /channel-assets 请求 404（表现为预览图不显示，
 * 但列表接口走 /news 正常，故「能看到图片大小」）；dev 由 Vite proxy /news/channel-assets 转发。
 * DB 存储的仍是干净的相对路径，仅渲染时拼接。
 */
function assetPreviewUrl(path) {
  if (!path) return ''
  if (/^https?:\/\//.test(path)) return path
  return withAppPrefix(path)
}

/**
 * 缩略图 URL：附文件 mtime 作版本号。
 * 封面插画可能被重制替换（同路径换图），不带版本号时浏览器会沿用旧缓存，
 * 表现为「封面图片未正常显示 / 显示旧图」。注意写入 cover_url 的仍是干净的 p.url。
 */
function coverPreviewUrl(preset) {
  const base = assetPreviewUrl(preset.url)
  return preset.mtime ? `${base}?v=${preset.mtime}` : base
}

/** 点击缩略图即套用该预制封面（写入 cover_url，保存时随表单提交） */
function applyCoverPreset(preset) {
  form.cover_url = preset.url
  coverPickerVisible.value = false
  ElMessage.success(`已套用封面：${preset.name}`)
}

async function doUploadIcon(opt) {
  if (!form.id) return
  iconUploading.value = true
  try {
    const res = await uploadChannelIcon(form.id, opt.file)
    form.icon_url = res?.icon_url || form.icon_url
    iconPreviewBroken.value = false
    ElMessage.success('图标已上传')
  } catch (e) {
    // 错误提示由拦截器统一处理
  } finally {
    iconUploading.value = false
  }
}

async function onGenerateIcon() {
  if (!form.id || !iconPrompt.value.trim()) return
  iconGenerating.value = true
  try {
    const res = await generateChannelIcon(form.id, iconPrompt.value.trim())
    form.icon_url = res?.icon_url || form.icon_url
    iconPreviewBroken.value = false
    ElMessage.success('AI 图标已生成并设为频道图标')
  } catch (e) {
    // 失败提示由拦截器统一处理（含网络不可达的明确文案）
  } finally {
    iconGenerating.value = false
  }
}

// ===== T00656 讲书稿模式（编辑弹窗内） =====
const bookPoolOn = ref(false)
const bookPoolLoading = ref(false)
const poolDialogVisible = ref(false)

/** 编辑打开时读取该频道的讲书稿模式状态（驱动书源灰显与链接展示） */
async function loadBookPoolState(channelId) {
  try {
    const data = await getScriptMode(channelId)
    bookPoolOn.value = !!data?.enabled
  } catch (e) {
    bookPoolOn.value = false
  }
}

/** 弹窗内切换讲书稿模式（幂等；失败回滚开关显示） */
async function onToggleBookPool(val) {
  // T00715：频道 id 在 form.id（editing 只是布尔标志，editing.value.id === undefined）
  if (!form.id) {
    bookPoolOn.value = false
    ElMessage.warning('请先保存频道，再配置讲书稿模式')
    return
  }
  // C67：讲书稿模式对任何频道类型都生效，但改写模板只有 audiobook 会注入书籍解读专项
  // 约束；非有声读物开启后，书稿按该频道的默认提示词改写。用**已保存**的频道类型判断
  // （改写读的是库里的值，本弹窗里改完类型还没保存时不算数）。
  const persistedType = editingRow.value?.channel_type || form.channel_type
  if (val && persistedType !== 'audiobook') {
    const label = CHANNEL_TYPE[persistedType]?.label || persistedType
    const goOn = await ElMessageBox.confirm(
      `当前频道类型是「${label}」，不是有声读物。开启后仍会按书单顺序逐日取书，`
        + `但改写沿用该频道类型的默认提示词（资讯频道即资讯风格），不会注入书籍解读专项约束。\n\n`
        + '如果这个频道是给听书准备的，建议先保存并把类型改为「有声读物」，再开启。',
      '该频道不是有声读物',
      { type: 'warning', confirmButtonText: '仍然开启', cancelButtonText: '暂不开启' },
    ).then(() => true).catch(() => false)
    if (!goOn) {
      bookPoolOn.value = false
      return
    }
  }
  bookPoolLoading.value = true
  try {
    const res = await setScriptMode(form.id, val)
    bookPoolOn.value = !!res?.enabled
    ElMessage[res?.changed ? 'success' : 'info'](res?.message || (val ? '已开启讲书稿模式' : '已关闭讲书稿模式'))
  } catch (e) {
    bookPoolOn.value = !val
  } finally {
    bookPoolLoading.value = false
  }
}

function openEdit(row) {
  editing.value = true
  editingRow.value = row
  draftRestored.value = false
  form.id = row.id
  form.name = row.name
  form.description = row.description || ''
  form.is_active = row.is_active ? 1 : 0
  // 展示排序权重：后端未返回时回退 0，保持与默认值一致
  form.display_order = row.display_order ?? 0
  form.schedule_time = row.schedule_time || ''
  form.intro_prompt = row.intro_prompt || ''
  form.outro_prompt = row.outro_prompt || ''
  form.constraint_prompt = row.constraint_prompt || ''
  form.rewrite_template = row.rewrite_template || ''
  form.search_prompt = row.search_prompt || ''
  form.auto_generate_prompts = false
  form.bgm_path = row.bgm_path || null
  form.bgm_volume = row.bgm_volume !== null && row.bgm_volume !== undefined ? row.bgm_volume : 0.15
  // 频道未显式配置段间静音（NULL）即视为继承全局，勾选"继承全局"
  form.inherit_segment_gap = (row.segment_gap_sec === null || row.segment_gap_sec === undefined)
  form.segment_gap_sec = row.segment_gap_sec !== null && row.segment_gap_sec !== undefined ? row.segment_gap_sec : 0.5
  // 频道未显式配置段间 BGM 模式（NULL）即视为继承全局
  form.inherit_bgm_gap = (row.bgm_gap_mode === null || row.bgm_gap_mode === undefined)
  form.bgm_gap_mode = row.bgm_gap_mode || 'continuous'
  form.enable_thinking_question = row.enable_thinking_question !== null && row.enable_thinking_question !== undefined ? row.enable_thinking_question : 1
  // RSS 源：后端存储为 JSON 数组字符串，前端解析为数组用于多选绑定
  try {
    form.rss_sources = row.rss_sources ? JSON.parse(row.rss_sources) : []
  } catch {
    form.rss_sources = []
  }
  // 书籍 RSS 源：仅 audiobook 频道使用，同样 JSON 数组字符串解析
  try {
    form.book_rss_sources = row.book_rss_sources ? JSON.parse(row.book_rss_sources) : []
  } catch {
    form.book_rss_sources = []
  }
  // T00656：读取讲书稿模式状态（驱动数据源配置区的灰显与素材池链接）
  loadBookPoolState(row.id)
  form.icon_url = row.icon_url || ''
  iconPreviewBroken.value = false
  iconPrompt.value = ''
  form.keywords = row.keywords || ''
  // 素材回溯：后端返回 null 表示继承动态回溯，对应不勾选自定义；
  // 非 null 则回填天数并勾选自定义，使 el-input-number 可编辑
  form.material_lookback_days = (row.material_lookback_days !== null && row.material_lookback_days !== undefined)
    ? row.material_lookback_days
    : null
  form.lookbackEnabled = form.material_lookback_days !== null
  // 最短时长：后端返回 null 表示未配置（按频道类型动态默认），对应不勾选自定义
  form.min_duration_sec = (row.min_duration_sec !== null && row.min_duration_sec !== undefined)
    ? row.min_duration_sec
    : null
  form.minDurationEnabled = form.min_duration_sec !== null
  // 扩展 / 学习频道字段回填
  form.channel_type = row.channel_type || 'news'
  form.type_label = row.type_label || ''
  form.selection_strategy = row.selection_strategy || ''
  // manual_material_ids 后端存 JSON 数组文本，解析为逗号分隔文本用于输入框
  try {
    const ids = row.manual_material_ids ? JSON.parse(row.manual_material_ids) : []
    form.manual_material_ids_text = Array.isArray(ids) ? ids.join(',') : ''
  } catch {
    form.manual_material_ids_text = ''
  }
  // enable_ad 为 0 表示关闭广告，其余（1/null）均视为投放
  form.enable_ad = (row.enable_ad === 0) ? 0 : 1
  form.disclaimer_level = row.disclaimer_level || 'none'
  form.cover_url = row.cover_url || ''
  promptCollapse.value = ['intro']
  activeTab.value = 'basic'
  showAudioPlayer.value = false
  bgmRecommendReason.value = ''
  sourcesRecommendReason.value = ''
  loadBgmList()
  loadRssSources()
  loadBookRssSources()
  // C18（FR-UX-704）：每次开弹窗重新计「已即时生效」清单，避免把上一频道的推荐项带过来
  immediateSaved.value = []
  // C24：T00828 的草稿恢复原本写在 openCreate 里，而那里 form.id 恒为 null，
  // 编辑态关窗存下的草稿（id=真实频道）永远匹配不上——写了等于没写。
  // 这里按行 id 恢复，并且只套用与服务器值确实不同的字段：一个「无改动草稿」
  // 不该让表单看起来被改过。
  try {
    const draft = JSON.parse(localStorage.getItem('mb_channel_draft') || 'null')
    if (draft && draft.id === row.id) {
      const changed = Object.keys(draft).filter(
        (k) => k in form && JSON.stringify(draft[k]) !== JSON.stringify(form[k]),
      )
      if (changed.length) {
        Object.assign(form, draft)
        draftRestored.value = true
      }
    }
  } catch { /* 草稿损坏则忽略 */ }
  dialogVisible.value = true
}

function discardDraft() {
  localStorage.removeItem('mb_channel_draft')
  const row = editingRow.value
  if (row) openEdit(row)
}

async function handleSubmit() {
  try {
    await formRef.value.validate()
  } catch {
    // T00732 校验失败：自动切到含出错字段的页签（当前唯一必填 name 在「基础信息」），避免错误提示藏在未激活页签里
    activeTab.value = 'basic'
    return
  }
  submitting.value = true
  try {
    // rss_sources 数组序列化为 JSON 字符串存储，空数组序列化为 "[]"
    const rssSourcesJson = JSON.stringify(form.rss_sources || [])
    // 书籍 RSS 源同样序列化为 JSON 字符串（仅 audiobook 频道使用）
    const bookRssSourcesJson = JSON.stringify(form.book_rss_sources || [])
    // 扩展 / 学习频道字段：manual_material_ids 仅在 manual 策略且文本非空时
    // 序列化为 JSON 数组；否则提交 null（清空/禁用），避免脏数据残留
    const extPayload = {
      channel_type: form.channel_type,
      type_label: form.type_label || null,
      selection_strategy: form.selection_strategy || null,
      manual_material_ids:
        form.selection_strategy === 'manual' && form.manual_material_ids_text
          ? JSON.stringify(
              form.manual_material_ids_text
                .split(',')
                .map((s) => parseInt(s.trim(), 10))
                .filter((n) => !Number.isNaN(n)),
            )
          : null,
      enable_ad: form.enable_ad,
      disclaimer_level: form.disclaimer_level,
      cover_url: form.cover_url || null,
    }
    if (editing.value) {
      // 编辑：提交所有字段（空字符串表示清空，后端会判断）
      await updateChannel(form.id, {
        name: form.name,
        description: form.description,
        is_active: form.is_active,
        display_order: form.display_order,
        schedule_time: form.schedule_time || '',
        intro_prompt: form.intro_prompt,
        outro_prompt: form.outro_prompt,
        constraint_prompt: form.constraint_prompt,
        rewrite_template: form.rewrite_template,
        search_prompt: form.search_prompt,
        bgm_path: form.bgm_path || '',
        bgm_volume: form.bgm_volume,
        // 勾选继承全局时提交 null，让频道回退到 AI 服务页的全局段间静音；
        // 否则使用本页滑块值，覆盖全局配置
        segment_gap_sec: form.inherit_segment_gap ? null : form.segment_gap_sec,
        // 段间 BGM 模式：继承全局则提交 null，否则提交具体模式
        bgm_gap_mode: form.inherit_bgm_gap ? null : form.bgm_gap_mode,
        enable_thinking_question: form.enable_thinking_question,
        rss_sources: rssSourcesJson,
        book_rss_sources: bookRssSourcesJson,
        keywords: form.keywords || '',
        // 素材回溯：未勾选自定义则提交 null 继承动态；勾选则用 el-input-number 的值
        material_lookback_days: form.lookbackEnabled ? form.material_lookback_days : null,
        // 最短时长：未勾选自定义则显式提交 null，清除频道级覆盖并回落动态默认
        min_duration_sec: form.minDurationEnabled ? form.min_duration_sec : null,
        ...extPayload,
      })
      ElMessage.success('已更新')
    } else {
      // 新增：仅提交基本信息 + 定时 + AI生成标志 + BGM + 数据源配置 + 扩展字段，
      // 提示词由 AI 生成或留空
      // C15（FR-UX-704）：新增同样提交「启用」开关——此前请求体没有 is_active，
      // 后端只能无条件建已启用频道，关掉开关创建的频道当天就被调度抓稿。
      const created = await createChannel({
        name: form.name,
        description: form.description,
        is_active: form.is_active,
        display_order: form.display_order,
        schedule_time: form.schedule_time || null,
        auto_generate_prompts: form.auto_generate_prompts,
        bgm_path: form.bgm_path || null,
        bgm_volume: form.bgm_volume,
        // 新增频道同样支持继承全局段间静音（提交 null）
        segment_gap_sec: form.inherit_segment_gap ? null : form.segment_gap_sec,
        // 段间 BGM 模式：继承全局则提交 null，否则提交具体模式
        bgm_gap_mode: form.inherit_bgm_gap ? null : form.bgm_gap_mode,
        enable_thinking_question: form.enable_thinking_question,
        // T04111：新增态弹窗已有「全网搜索提示词」输入框，手填内容必须在创建时提交，
        // 否则除 AI 自动生成外的手填路径会被静默丢弃
        search_prompt: form.search_prompt,
        rss_sources: rssSourcesJson,
        book_rss_sources: bookRssSourcesJson,
        keywords: form.keywords || '',
        // 素材回溯：未勾选自定义则提交 null 继承动态；勾选则用填写的天数
        material_lookback_days: form.lookbackEnabled ? form.material_lookback_days : null,
        // 最短时长：未勾选自定义则提交 null，按频道类型动态默认
        min_duration_sec: form.minDurationEnabled ? form.min_duration_sec : null,
        ...extPayload,
      })
      ElMessage.success('已创建')
      // T04117：AI 提示词生成失败不再静默——创建仍成功，但原因必须让用户看到
      notifyAiWarnings(created?.ai_generate_warnings)
    }
    // T00828：保存成功清除弹窗草稿
    localStorage.removeItem('mb_channel_draft')
    immediateSaved.value = []
    dialogVisible.value = false
    await loadList()
  } finally {
    submitting.value = false
  }
}

// T00828：取消关闭弹窗时保存未提交草稿（仅编辑态、有 id 时），供同频道重开恢复
// C18：弹窗里若有「已即时生效」的 AI 推荐项，取消必须如实说明这些不会被撤销——
// 旧文案承诺「放弃修改」，实际上一半配置已经写进库了。
async function prepareCloseDialog() {
  if (immediateSaved.value.length) {
    const goOn = await ElMessageBox.confirm(
      `以下配置已由 AI 推荐并即时保存到频道，点「仍要关闭」不会撤销它们：\n${immediateSaved.value
        .map((s) => `· ${s}`)
        .join('\n')}\n\n未保存的手动修改仍会被丢弃（编辑态会留本地草稿）。`,
      '有配置已即时生效',
      { type: 'warning', confirmButtonText: '仍要关闭', cancelButtonText: '继续编辑' },
    ).then(() => true).catch(() => false)
    if (!goOn) return false
  }
  if (editing.value && form.id) {
    try {
      localStorage.setItem('mb_channel_draft', JSON.stringify(form))
    } catch { /* localStorage 不可用时降级：不保存草稿 */ }
  }
  immediateSaved.value = []
  return true
}

async function onCancelDialog() {
  if (await prepareCloseDialog()) dialogVisible.value = false
}

// 右上角 X / Esc 也走同一收口：不能绕过草稿保存与「已即时生效」提醒
async function onBeforeDialogClose(done) {
  if (await prepareCloseDialog()) done()
}

async function handleToggle(row, val) {
  // val 为整数 1（启用）或 0（禁用），与 el-switch active-value/inactive-value 一致。
  // 行级 pending：请求期间禁用开关，同一行不可能并发发出两次状态写。
  if (togglePendingIds.value.has(row.id)) return
  const before = row.is_active
  togglePendingIds.value.add(row.id)
  // 先把视觉状态落到用户刚点的值；失败再回滚到请求前的确定值。
  row.is_active = val
  try {
    const updated = await updateChannel(row.id, { is_active: val })
    // 以服务端返回为准，而不是只信本地布尔；后端没回字段时才用请求值兜底。
    row.is_active = updated?.is_active === 0 || updated?.is_active === 1
      ? updated.is_active
      : val
    ElMessage.success(row.is_active ? '已启用' : '已禁用')
  } catch {
    // 失败回滚到本次操作前的值，不碰其他行的状态。
    row.is_active = before
  } finally {
    togglePendingIds.value.delete(row.id)
  }
}

async function handleDelete(row) {
  // 防重复点击：同一行删除中直接忽略
  if (deletingIds.value.has(row.id)) return
  // 先取真实连带影响再确认；预览失败不得降级成「只有一句不可恢复」的空确认（C10）
  let preview = null
  try {
    // 静默：失败提示由下面的 catch 以「已禁止删除」的完整语义给出，避免拦截器再弹一条
    preview = await deleteChannelPreview(row.id, { silent: true })
  } catch (e) {
    ElMessage.error(`无法获取删除影响面预览，已禁止删除：${e?.message || '请重试'}`)
    return
  }
  const ok = await dangerConfirm({
    action: '删除频道',
    target: `频道「${row.name}」`,
    scope: `书单 ${preview.book_pool_items} 本 / 素材 ${preview.materials} 条 / 工作流 ${preview.workflows} 条`,
    lines: [
      `· 讲书稿书单 ${preview.book_pool_items} 条随频道一并删除（外键 ON DELETE CASCADE）；`,
      `· 素材 ${preview.materials} 条仅把 channel_id 置空（解绑），正文保留并回到全局素材池；`,
      `· 关联工作流 ${preview.workflows} 条仅把 channel_id 置空，记录本身保留。`,
    ],
    irreversible: '此操作不可恢复：频道及其书单没有回收站，只能靠事先备份还原。',
    confirmWord: row.name,
    confirmLabel: '确认删除',
  })
  if (!ok) return
  deletingIds.value.add(row.id)
  try {
    await deleteChannel(row.id)
    ElMessage.success('已删除')
    await loadList()
  } catch (e) {
    console.warn('handleDelete failed:', e)
  } finally {
    deletingIds.value.delete(row.id)
  }
}

/**
 * T04117：展示后端回传的 AI 生成失败原因（ai_generate_warnings）。
 * 账号级错误（401/402/403、余额不足）重试无效，必须停留足够久让用户读完再操作。
 */
function notifyAiWarnings(warnings) {
  if (!Array.isArray(warnings) || !warnings.length) return false
  ElMessage.warning(`AI 提示词未完整生成：${warnings.join('；')}`, {
    duration: 10000,
    showClose: true,
  })
  return true
}

async function handleGeneratePrompts() {
  if (!form.id) return
  generating.value = true
  try {
    const data = await generateChannelPrompts(form.id)
    // AI 生成后回填到表单，用户可继续编辑后保存
    form.intro_prompt = data.intro_prompt || ''
    form.outro_prompt = data.outro_prompt || ''
    form.constraint_prompt = data.constraint_prompt || ''
    form.rewrite_template = data.rewrite_template || ''
    form.search_prompt = data.search_prompt || ''
    if (!notifyAiWarnings(data.ai_generate_warnings)) {
      ElMessage.success('AI 已生成提示词，可编辑后点击确认保存')
    }
  } catch (e) {
    console.warn('handleGeneratePrompts failed:', e)
  } finally {
    generating.value = false
  }
}

// ===== BGM 操作 =====

function handleBgmChange() {
  // 切换 BGM 时重置试听播放器和推荐理由
  showAudioPlayer.value = false
  bgmRecommendReason.value = ''
}

function handlePreviewBgm() {
  // 切换显隐实现"点击试听"交互：已显示则隐藏，未显示则展示并自动播放
  if (showAudioPlayer.value) {
    showAudioPlayer.value = false
    return
  }
  showAudioPlayer.value = true
  // DOM 更新后自动播放，避免用户再点一次
  setTimeout(() => {
    if (audioPlayerRef.value) {
      audioPlayerRef.value.play().catch(() => {
        // 浏览器自动播放策略可能阻止，忽略错误，用户可手动点击播放
      })
    }
  }, 100)
}

function handleBgmBeforeUpload(file) {
  // 客户端预校验：类型 + 大小，避免无效上传浪费带宽
  const allowedExts = ['.mp3', '.wav', '.m4a', '.aac', '.ogg']
  const ext = '.' + (file.name.split('.').pop() || '').toLowerCase()
  if (!allowedExts.includes(ext)) {
    ElMessage.error(`不支持的格式：${ext}，允许：${allowedExts.join(', ')}`)
    return false
  }
  if (file.size > 20 * 1024 * 1024) {
    ElMessage.error('文件过大，上限 20MB')
    return false
  }
  return true
}

async function handleBgmUpload({ file }) {
  uploadingBgm.value = true
  uploadProgress.value = 0
  try {
    const data = await uploadBgmFile(file, (p) => {
      uploadProgress.value = p
    })
    // 上传成功后自动选中，并刷新 BGM 列表
    form.bgm_path = data.path
    ElMessage.success(`BGM「${data.name}」上传成功`)
    await loadBgmList()
  } catch (e) {
    console.warn('BGM 上传失败:', e)
  } finally {
    uploadingBgm.value = false
    uploadProgress.value = 0
  }
}

async function handleRecommendBgm() {
  if (!form.id) return
  recommendingBgm.value = true
  try {
    const data = await recommendChannelBgm(form.id)
    if (data.path) {
      form.bgm_path = data.path
      bgmRecommendReason.value = data.reason || ''
      // 推荐成功后立即保存到 DB，避免用户忘记点"确认"导致 BGM 配置丢失
      // 后端 ChannelUpdateRequest 字段均为 Optional，支持部分更新
      await updateChannel(form.id, {
        bgm_path: data.path,
        bgm_volume: form.bgm_volume,
      })
      markImmediateSaved('BGM 配置（bgm_path / bgm_volume）')
      ElMessage.success('AI 已推荐 BGM 并即时保存到频道（点「取消」不会撤销），可试听效果')
    } else {
      ElMessage.warning('AI 未能推荐合适的 BGM')
    }
  } catch (e) {
    console.warn('BGM 推荐失败:', e)
  } finally {
    recommendingBgm.value = false
  }
}

// ===== RSS 源 + 关键词推荐 =====

async function handleRecommendSources() {
  if (!form.id) return
  recommendingSources.value = true
  try {
    const data = await recommendChannelSources(form.id)
    const recommendedSources = Array.isArray(data.rss_sources) ? data.rss_sources : []
    const recommendedKeywords = data.keywords || ''
    // 推荐结果可能为空（LLM 全部幻觉时），此时仅展示理由但不清空用户已有配置
    // 避免误覆盖用户手动配置，与 BGM 推荐的"有结果才覆盖"策略保持一致
    if (recommendedSources.length === 0 && !recommendedKeywords) {
      sourcesRecommendReason.value = data.reason || ''
      ElMessage.warning('AI 未能推荐合适的 RSS 源与关键词')
      return
    }
    // rss_sources 为空数组表示"走全局模式"（使用全部源），与 keywords 配套使用：
    // 即便 LLM 仅推荐了关键词未推荐源，也按"全部源 + 关键词过滤"组合生效
    form.rss_sources = recommendedSources
    form.keywords = recommendedKeywords
    sourcesRecommendReason.value = data.reason || ''
    // 推荐成功后立即保存到 DB，与 BGM 推荐保持一致行为
    // rss_sources 需序列化为 JSON 字符串，与 handleSubmit 中的格式保持一致
    await updateChannel(form.id, {
      rss_sources: JSON.stringify(recommendedSources),
      keywords: recommendedKeywords,
    })
    markImmediateSaved('RSS 源与关键词（rss_sources / keywords）')
    ElMessage.success('AI 已推荐 RSS 源与关键词并即时保存到频道（点「取消」不会撤销）')
  } catch (e) {
    console.warn('RSS 源推荐失败:', e)
    // 失败时清空推荐理由，避免残留上次成功推荐的结果造成用户误解
    sourcesRecommendReason.value = ''
  } finally {
    recommendingSources.value = false
  }
}

onMounted(() => {
  compactQuery = window.matchMedia('(max-width: 1366px)')
  syncCompactTable(compactQuery)
  compactQuery.addEventListener('change', syncCompactTable)
  loadList()
})

onBeforeUnmount(() => {
  compactQuery?.removeEventListener('change', syncCompactTable)
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

// C24：恢复草稿的提示条压在页签上方，和表单一起滚动
.draft-restored {
  margin-bottom: 12px;
}

// T00732 编辑弹窗页签布局：内容区限高内部滚动，弹窗不再随表单无限拉长
.edit-tabs {
  :deep(.el-tabs__header) {
    margin-bottom: 16px;
  }

  :deep(.el-tabs__content) {
    /* 62vh：1440×1000 走查时图标异常说明会被 56vh 裁在折叠线下方；
       放宽后基础信息页签无需滚动即可看到「保存后才能上传/AI 生成」与图标异常原因 */
    max-height: 62vh;
    overflow-y: auto;
  }
}

.channel-management {
  .top-bar {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 16px;
  }

  .list-filters {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  .list-footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-top: 14px;
  }

  .list-total {
    color: $color-text-secondary;
    font-size: 13px;
  }

  // 1280/1440 两档列显隐由 compactTable 在模板里卸载列；el-table 的列宽计算不认 CSS display:none。
  .text-muted {
    color: $color-text-secondary;
  }

  // 合并列里的次要值：类型/广告
  .cell-subtext {
    margin-left: 6px;
    font-size: 12px;
    color: $color-text-secondary;
    white-space: nowrap;
  }

  .row-actions {
    display: flex;
    align-items: center;
    gap: 4px;
    justify-content: flex-end;

    // 行内两个文字操作按钮，压缩水平内边距让「编辑/删除」都完整落在 140px 列内
    :deep(.icon-btn) {
      padding-left: 4px;
      padding-right: 4px;
    }
  }

  .form-tip {
    margin-left: 12px;
    font-size: 12px;
    color: $color-text-secondary;
  }

  .form-tip--warning {
    color: var(--el-color-warning);
  }

  // BGM 控制区：按钮组横向排列，避免换行错乱
  .bgm-controls {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  // 段间静音控制区：复选框 + 滑块横向排列，对齐基线
  .gap-controls {
    display: flex;
    align-items: center;
    gap: 4px;
    flex-wrap: nowrap;
  }

  // 素材回溯控制区：复选框 + 数字输入 + 提示横向排列
  .lookback-wrap {
    display: flex;
    align-items: center;
    gap: 8px;
    flex-wrap: wrap;
  }

  // AI 推荐理由：弱化背景突出文本，BGM/RSS 推荐共用此类
  .recommend-reason {
    margin-top: 8px;
    padding: 6px 10px;
    font-size: 12px;
    color: $color-text-secondary;
    /* 品牌浅色 tint：原硬编码 EP 蓝 rgba(64,158,255,.08) 不随主题 */
    background: var(--color-primary-light);
    border-radius: 4px;
  }
}
</style>

<style scoped>
/* C18（FR-UX-704）：页脚左侧提示「AI 推荐已即时生效」——EP 的 footer 是右对齐 flex，
   margin-right:auto 把它推到最左边，与「取消/确认」并排但不抢按钮位置 */
.immediate-saved-tip {
  margin-right: auto;
  align-self: center;
  font-size: 12px;
  color: #e6a23c;
}

/*
 * T00730 频道图标编辑 + T00731 预制封面选择
 *
 * 说明：本块此前误置于上一个样式块结束标签之后，属 Vue 静默忽略的
 * 死样式（图标预览/操作区规则实际从未生效），T00731 一并修正为独立 scoped 块。
 */
.icon-editor {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}
.icon-preview {
  width: 72px;
  height: 72px;
  border-radius: 12px;
  border: 1px solid var(--color-border);
  flex-shrink: 0;
}
.icon-preview-empty {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  background: var(--el-fill-color-light);
}
.icon-preview-note {
  color: var(--el-text-color-placeholder);
  font-size: 10px;
  line-height: 1.2;
}
.icon-preview-broken {
  color: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
  border-color: var(--el-color-warning-light-5);
}
.icon-preview-broken .icon-preview-note {
  color: var(--el-color-warning);
}
.icon-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.ai-gen-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

/* T00731 封面编辑：3:4 预览 + 输入 + 选择按钮 */
.cover-editor {
  display: flex;
  align-items: flex-start;
  gap: 16px;
}
.cover-preview {
  width: 108px;
  height: 144px;
  border-radius: 8px;
  border: 1px solid var(--color-border);
  flex-shrink: 0;
}
.cover-preview-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  background: var(--el-fill-color-light);
}
.cover-fields {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.cover-fields .form-tip {
  flex-basis: 100%;
}

/* T00731 预制封面网格 */
.cover-picker {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(120px, 1fr));
  gap: 12px;
  max-height: 460px;
  overflow-y: auto;
  min-height: 120px;
}
.cover-picker-item {
  padding: 6px;
  border: 1px solid var(--color-border);
  border-radius: 8px;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s;
  text-align: center;
}
.cover-picker-item:hover {
  /* 原 EP 蓝 #409eff 不随主题：统一为品牌主色 + 主题阴影 */
  border-color: var(--color-primary);
  box-shadow: var(--shadow-md);
}
.cover-picker-item.active {
  border-color: var(--color-primary);
  background: var(--color-primary-light);
}
.cover-picker-thumb {
  width: 100%;
  aspect-ratio: 3 / 4;
  object-fit: cover;
  border-radius: 4px;
  display: block;
  background: var(--el-fill-color-light);
}
.cover-picker-name {
  margin-top: 6px;
  font-size: 12px;
  color: var(--color-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.cover-picker-meta {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.cover-picker-empty {
  grid-column: 1 / -1;
  padding: 24px 0;
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
</style>
