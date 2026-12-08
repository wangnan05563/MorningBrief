<template>
  <div data-guide="ai-config-page" class="page-container ai-config" v-loading="loading">
    <div class="top-bar">
      <IconButton
        type="primary"
        :icon="Check"
        :loading="saving"
        :disabled="!configReady || valuesNotLoaded"
        inline-text="保存配置"
        :btn-style="saveBtnStyle"
        label="保存配置"
        desc="保存当前配置"
        @click="handleSave"
      />
    </div>

    <!-- T02534 / F2：草稿恢复必须明示，并给出「丢弃并载入服务器值」的出口 -->
    <DraftRestoredBanner
      :visible="draftNotice > 0"
      :count="draftNotice"
      @keep="keepLocalDraft"
      @discard="discardLocalDraft"
    />

    <!-- T02487（FR-UX-104）：配置加载失败态 -->
    <ConfigLoadError
      :visible="configError"
      :message="configErrorMsg"
      :retrying="configRetrying"
      :draft-blocked="draftBlocked"
      @retry="retryLoad"
    />

    <!-- T02898：请求成功但读表失败 → 禁存；请求成功且读表成功 → 说明来源 -->
    <el-alert
      v-if="valuesNotLoaded"
      data-guide="ai-config-load-error"
      type="error"
      title="AI 配置表读取失败"
      :description="'已禁止保存：' + (provenance.load_error || '未返回原因')"
      :closable="false"
      show-icon
      style="margin-bottom: 16px"
    />
    <div
      v-else-if="provenance.loaded === true"
      class="config-provenance"
      data-guide="ai-config-provenance"
    >
      <span v-if="updatedAtText">库里最后一次修改：{{ updatedAtText }}</span>
      <span v-else>库里暂无记录</span>
      <el-tag v-if="fallbackNote" type="warning" effect="light" size="small">{{ fallbackNote }}</el-tag>
    </div>

    <el-tabs v-model="activeTab" class="config-tabs" @tab-change="handleTabChange">
      <!-- LLM 配置 -->
      <el-tab-pane label="LLM 大模型" name="llm">
        <el-card shadow="never">
          <!-- 预设选择 -->
          <div class="preset-section">
            <span class="section-label">快速选择提供商：</span>
            <el-select
              v-model="selectedPreset"
              placeholder="选择预设"
              @change="applyPreset"
              style="width: 200px"
            >
              <el-option
                v-for="p in presets"
                :key="p.key"
                :label="p.label"
                :value="p.key"
              />
            </el-select>
            <el-link
              v-if="currentPreset?.api_key_url"
              :href="currentPreset.api_key_url"
              target="_blank"
              type="primary"
              underline="hover"
              style="margin-left: 12px"
            >
              获取 API Key
            </el-link>
            <div class="preset-actions">
              <IconButton
                :icon="RefreshLeft"
                :loading="clearingScope === 'llm'"
                :disabled="!configReady"
                style="margin-left: auto"
                label="恢复初始配置"
                inline-text="恢复初始配置"
                :btn-style="warningActionStyle"
                desc="清除 LLM 配置与全部预设（回退 .env 默认值）"
                @click="handleResetConfig('llm')"
              />
            </div>
          </div>

          <el-form data-guide="ai-config-form" :model="llmForm" label-width="120px" class="config-form">
            <el-divider content-position="left">节目参数（时长/字数联动）</el-divider>
            <el-form-item label="目标时长">
              <el-slider
                v-model="llmForm.target_duration_sec"
                :min="180" :max="1200" :step="30"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">默认 600 秒（10 分钟），与稿件字数反向关联</span>
            </el-form-item>
            <el-form-item label="段间静音">
              <el-slider
                v-model="llmForm.segment_gap_sec"
                :min="0" :max="3" :step="0.1"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">TTS 段间留白（秒），默认 0.5s，BGM 在此时段自然浮现</span>
            </el-form-item>
            <el-form-item label="最大段数">
              <el-input-number
                v-model="llmForm.llm_max_script_segments"
                :min="3" :max="40" :step="1"
                style="width: 160px"
              />
              <span class="field-tip">单期节目最大段数上限，默认 10；听书 30 分钟档建议 18~20（T00584）</span>
            </el-form-item>
            <el-form-item label="预期字数">
              <el-tag type="info">
                当前配置下需约 {{ calculatedWords }} 字
                （{{ calculatedSegments }} 段 × {{ calculatedWordsPerSeg }} 字/段 + 开场白/结尾 145 字）
              </el-tag>
              <span class="field-tip">{{ rateEstimateBasis }}</span>
            </el-form-item>
            <el-form-item label="API Key">
              <el-input
                v-model="llmForm.api_key"
                :type="showLlmKey ? 'text' : 'password'"
                placeholder="输入 LLM API Key（留空表示沿用已保存的 Key）"
              >
                <template #append>
                  <IconButton
                    :icon="showLlmKey ? Hide : View"
                    :label="showLlmKey ? '隐藏' : '显示'"
                    desc="切换密钥可见性"
                    :btn-style="eyeBtnStyle"
                    @click="showLlmKey = !showLlmKey"
                  />
                </template>
              </el-input>
              <div class="field-tip">
                清空这一栏并保存不会删除已保存的 Key（留空＝不修改）；要清除请点右上角「恢复初始配置」
              </div>
            </el-form-item>
            <el-form-item label="Base URL">
              <el-input v-model="llmForm.base_url" placeholder="OpenAI 兼容 API 地址" />
            </el-form-item>
            <el-form-item label="模型名称">
              <div class="model-picker">
                <el-select
                  v-model="llmForm.model"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  placeholder="选择或输入模型名称，如 qwen-max"
                  style="flex: 1"
                >
                  <el-option
                    v-for="m in modelList"
                    :key="m.id"
                    :label="m.owned_by ? `${m.id}（${m.owned_by}）` : m.id"
                    :value="m.id"
                  />
                </el-select>
                <IconButton
                  :icon="Refresh"
                  :loading="fetchingModels"
                  inline-text="拉取模型"
                  :btn-style="neutralActionStyle"
                  label="拉取可用模型"
                  desc="从当前 Base URL 拉取可用模型列表"
                  @click="handleFetchModels"
                />
              </div>
              <span class="field-tip">点击「拉取可用模型」回填下拉选项；也可直接输入列表外的模型名</span>
            </el-form-item>
            <el-form-item label="超时(秒)">
              <el-input-number v-model="llmForm.timeout_sec" :min="5" :max="120" />
              <span class="field-tip">批量任务（改写/合成）的单次调用超时，到点按失败重试</span>
            </el-form-item>
            <!-- FR-UX-701 / T02515：知识库问答单独一个超时，不能复用上面那个 30s，
                 否则 ACC-UX-701「长回答（>60s）不中断」必然失败。
                 上限 125s 是硬约束：前端等 130s（api/aiChat.js 的 AI_CHAT_TIMEOUT_MS），
                 后端必须先到点，用户才会看到「超时可重试」而不是一条网络错误。
                 INT-UX-05 / T02528：这对区间现在由后端 PUT /ai/config 强制校验，
                 页面上的 min/max 只是把同一对数字显示出来（越界时后端整份拒收）。 -->
            <el-form-item label="问答超时(秒)">
              <el-input-number v-model="llmForm.chat_timeout_sec" :min="30" :max="125" />
              <span class="field-tip" data-guide="ai-chat-timeout-tip">知识库问答（/ai/chat）的等待上限，可配 30–125 秒（前端 130 秒兜底，后端必须先到点才给得出「超时可重试」）。网关不是约束：实测经 Tailscale Funnel 的长请求 300 秒不断流，要改的只有这两个数</span>
            </el-form-item>
            <el-form-item label="重试次数">
              <el-input-number v-model="llmForm.retry_attempts" :min="0" :max="10" />
            </el-form-item>
            <el-form-item>
              <IconButton
                type="primary"
                plain
                :icon="Connection"
                :loading="testingLlm"
                inline-text="测试连接"
                :btn-style="primaryOutlineStyle"
                label="测试连接"
                desc="测试 LLM 连接是否正常"
                @click="handleTestLLM"
              />
              <el-tag
                v-if="llmTestResult"
                :type="llmTestResult.success ? 'success' : 'danger'"
                style="margin-left: 12px"
              >
                {{ llmTestResult.message }}
              </el-tag>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>

      <!-- TTS 配置 -->
      <el-tab-pane label="TTS 语音合成" name="tts">
        <el-card shadow="never">
          <!-- 输出档位只读展示（T01871）：码率与采样率成组生效，刻意不给写入口 -->
          <el-alert v-if="audioProfile" type="info" :closable="false" class="profile-alert">
            <template #title>
              成品输出档位：{{ audioProfile.label }}（{{ audioProfile.bitrate }} @ {{ audioProfile.sample_rate }}Hz）
              <el-tag v-if="audioProfile.overridden" type="warning" size="small" style="margin-left: 8px">
                已被 .env 单独覆盖
              </el-tag>
            </template>
            <div class="profile-detail">
              <span v-for="p in audioProfile.profiles" :key="p.profile" class="profile-chip">
                {{ p.label }} {{ p.bitrate }}@{{ p.sample_rate }}
              </span>
              <span class="profile-tip">
                拼接中间态 PCM 约 {{ audioProfile.pcm_kb_per_sec }} KB/s。档位调整改 backend/.env 的
                AUDIO_PROFILE，需真机兼容与人工试听收口后才建议设为默认。
              </span>
            </div>
          </el-alert>

          <!-- Provider 选择 -->
          <div class="preset-section">
            <span class="section-label">TTS 引擎：</span>
            <el-select
              v-model="ttsForm.provider"
              placeholder="选择 TTS Provider"
              @change="handleProviderChange"
              style="width: 320px"
            >
              <el-option
                v-for="p in ttsProviders"
                :key="p.key"
                :label="p.label"
                :value="p.key"
              />
            </el-select>
            <el-tag
              v-if="['edge', 'kokoro', 'piper'].includes(ttsForm.provider)"
              type="success"
              style="margin-left: 12px"
            >
              免费 · 无需 API Key
            </el-tag>
          </div>

          <!-- TTS 交叉音色（段落间轮流换声，避免同质化） -->
          <el-divider content-position="left">交叉音色（段落轮流换声，避免同质化）</el-divider>
          <el-form :model="ttsForm.cross_voice" label-width="120px" class="config-form">
            <el-form-item label="启用交叉音色">
              <el-switch v-model="ttsForm.cross_voice.enabled" />
              <span class="field-tip" style="margin-left: 12px;">
                开启后，稿件各段落将按所选策略轮流使用不同音色，避免单一音色同质化
              </span>
            </el-form-item>
            <el-form-item label="切换策略">
              <el-select v-model="ttsForm.cross_voice.strategy" style="width: 220px">
                <el-option label="轮流（段落依次轮换）" value="round_robin" />
                <el-option label="随机（避免相邻重复）" value="random" />
                <el-option label="每隔 N 段切换" value="interval" />
              </el-select>
              <el-input-number
                v-if="ttsForm.cross_voice.strategy === 'interval'"
                v-model="ttsForm.cross_voice.interval"
                :min="1" :max="20" :step="1"
                controls-position="right"
                style="margin-left: 12px; width: 140px;"
              />
              <span v-if="ttsForm.cross_voice.strategy === 'interval'" class="field-tip" style="margin-left: 8px;">段</span>
            </el-form-item>
            <el-form-item label="音色组合">
              <el-select
                v-model="currentCrossVoiceList"
                multiple
                filterable
                collapse-tags
                collapse-tags-tooltip
                :disabled="crossVoiceDisabledForProvider"
                placeholder="选择 2 个及以上音色"
                style="width: 520px;"
              >
                <el-option
                  v-for="v in voices"
                  :key="v.key"
                  :label="v.label"
                  :value="v.key"
                />
              </el-select>
              <!-- T00388：官方音色同步，同步后音色组合下拉即时刷新 -->
              <voice-sync-button
                :provider="ttsForm.provider"
                :disabled="crossVoiceDisabledForProvider"
                @synced="onVoicesSynced"
              />
              <span class="field-tip" style="margin-left: 12px;">
                至少选 2 个；当前引擎：{{ ttsProviderLabel }}
                <template v-if="crossVoiceDisabledForProvider">（Piper 为单说话人模型，交叉音色不生效）</template>
              </span>
            </el-form-item>
            <el-alert
              v-if="crossVoiceInsufficientForProvider"
              data-guide="ai-cross-voice-warning"
              type="warning"
              :closable="false"
              show-icon
              title="交叉音色当前不会生效"
              :description="crossVoiceWarningDescription"
              style="margin-top: 4px;"
            />
          </el-form>

          <!-- 阿里云 NLS 配置 -->
          <el-form
            v-if="ttsForm.provider === 'aliyun'"
            :model="ttsForm"
            label-width="120px"
            class="config-form"
          >
            <div class="preset-section" style="border-bottom: none; padding-bottom: 0;">
              <span class="section-label">获取密钥：</span>
              <el-link
                href="https://ram.console.aliyun.com/manage/ak"
                target="_blank"
                type="primary"
                underline="hover"
                style="margin-right: 16px"
              >
                AccessKey 管理
              </el-link>
              <el-link
                href="https://nls-portal.console.aliyun.com/applist"
                target="_blank"
                type="primary"
                underline="hover"
              >
                NLS 项目 AppKey
              </el-link>
            </div>
            <el-form-item label="AccessToken">
              <el-input
                v-model="ttsForm.api_key"
                :type="showTtsKey ? 'text' : 'password'"
                placeholder="NLS AccessToken（32位hex，非 AccessKey Secret）"
              >
                <template #append>
                  <IconButton
                    :icon="showTtsKey ? Hide : View"
                    :label="showTtsKey ? '隐藏' : '显示'"
                    desc="切换密钥可见性"
                    :btn-style="eyeBtnStyle"
                    @click="showTtsKey = !showTtsKey"
                  />
                </template>
              </el-input>
              <div class="field-tip">
                NLS 控制台「获取 Token」生成的访问令牌，不要填 AccessKey Secret；
                清空这一栏并保存不会删除已保存的凭证（留空＝不修改）；要作废请点下方「清除 TTS 凭证」
              </div>
            </el-form-item>
            <el-form-item label="App Key">
              <el-input
                v-model="ttsForm.appkey"
                :type="showTtsAppkey ? 'text' : 'password'"
                placeholder="NLS 项目 AppKey"
              >
                <template #append>
                  <IconButton
                    :icon="showTtsAppkey ? Hide : View"
                    :label="showTtsAppkey ? '隐藏' : '显示'"
                    desc="切换密钥可见性"
                    :btn-style="eyeBtnStyle"
                    @click="showTtsAppkey = !showTtsAppkey"
                  />
                </template>
              </el-input>
              <div class="field-tip">
                NLS 项目详情页的 AppKey（非 AccessKey ID）
              </div>
            </el-form-item>
            <el-form-item label="音色">
              <el-select v-model="ttsForm.voice" style="width: 240px">
                <el-option
                  v-for="v in voices"
                  :key="v.key"
                  :label="v.label"
                  :value="v.key"
                />
              </el-select>
              <!-- T00388：官方音色同步（阿里云无公开列表 API，按钮禁用并说明） -->
              <voice-sync-button :provider="ttsForm.provider" @synced="onVoicesSynced" />
            </el-form-item>
            <el-form-item label="采样率">
              <el-input-number v-model="ttsForm.sample_rate" :min="8000" :max="48000" :step="1000" />
            </el-form-item>
            <el-form-item label="音频格式">
              <el-select v-model="ttsForm.format" style="width: 120px">
                <el-option label="MP3" value="mp3" />
                <el-option label="WAV" value="wav" />
                <el-option label="PCM" value="pcm" />
              </el-select>
            </el-form-item>
            <el-form-item label="超时(秒)">
              <el-input-number v-model="ttsForm.timeout_sec" :min="10" :max="300" />
            </el-form-item>
            <el-form-item label="重试次数">
              <el-input-number v-model="ttsForm.retry_attempts" :min="0" :max="10" />
            </el-form-item>
            <el-form-item label="音量">
              <el-input-number v-model="ttsForm.aliyun_volume" :min="0" :max="100" />
              <span class="field-tip" style="margin-left: 8px">[0, 100]，默认 50</span>
            </el-form-item>
            <el-form-item label="语速">
              <el-input-number v-model="ttsForm.aliyun_speech_rate" :min="-500" :max="500" />
              <span class="field-tip" style="margin-left: 8px">[-500, 500]，默认 0</span>
            </el-form-item>
            <el-form-item label="基频">
              <el-input-number v-model="ttsForm.aliyun_pitch_rate" :min="-500" :max="500" />
              <span class="field-tip" style="margin-left: 8px">[-500, 500]，默认 0</span>
            </el-form-item>
          </el-form>

          <!-- Edge-TTS 配置（免费方案） -->
          <el-form
            v-else-if="ttsForm.provider === 'edge'"
            :model="ttsForm"
            label-width="120px"
            class="config-form"
          >
            <el-alert
              type="success"
              :closable="false"
              style="margin-bottom: 16px"
            >
              Edge-TTS 基于微软 Edge 浏览器在线 TTS 接口，音色与 Azure 神经网络
              音色同源。完全免费、无字符上限、无需 API Key。非官方接口，建议作为
              降级或开发调试方案。
            </el-alert>
            <el-form-item label="音色">
              <el-select v-model="ttsForm.edge_voice" style="width: 360px">
                <el-option
                  v-for="v in voices"
                  :key="v.key"
                  :label="v.label"
                  :value="v.key"
                />
              </el-select>
              <!-- T00388：同步微软官方 Azure Neural 目录 -->
              <voice-sync-button :provider="ttsForm.provider" @synced="onVoicesSynced" />
            </el-form-item>
            <el-form-item label="语速调节">
              <el-slider
                v-model="edgeRatePercent"
                :min="-50" :max="100" :step="5"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">
                当前倍率 {{ (edgeRatePercent / 100 + 1).toFixed(2) }}x，
                实际播报速率约 {{ Math.round(210 * (edgeRatePercent / 100 + 1)) }} 字/分
              </span>
            </el-form-item>
            <el-form-item label="音量调节">
              <el-input
                v-model="ttsForm.edge_volume"
                placeholder="如 +20% / -10%（可为空）"
              />
            </el-form-item>
            <el-form-item label="基频调节">
              <el-input
                v-model="ttsForm.edge_pitch"
                placeholder="如 +5Hz / -3Hz（可为空）"
              />
            </el-form-item>
          </el-form>

          <!-- 腾讯云 TTS 配置 -->
          <el-form
            v-else-if="ttsForm.provider === 'tencent'"
            :model="ttsForm"
            label-width="120px"
            class="config-form"
          >
            <el-alert
              type="info"
              :closable="false"
              style="margin-bottom: 16px"
            >
              腾讯云 TTS 凭证可复用 COS 的 SecretId/SecretKey（留空则自动回退到
              COS 配置）。免费额度：精品音色 800 万字符（3 个月内，需控制台领取）。
            </el-alert>
            <el-form-item label="SecretId">
              <el-input
                v-model="ttsForm.tencent_secret_id"
                :type="showTencentId ? 'text' : 'password'"
                placeholder="留空则回退到 COS_SECRET_ID"
              >
                <template #append>
                  <IconButton
                    :icon="showTencentId ? Hide : View"
                    :label="showTencentId ? '隐藏' : '显示'"
                    desc="切换密钥可见性"
                    :btn-style="eyeBtnStyle"
                    @click="showTencentId = !showTencentId"
                  />
                </template>
              </el-input>
            </el-form-item>
            <el-form-item label="SecretKey">
              <el-input
                v-model="ttsForm.tencent_secret_key"
                :type="showTencentKey ? 'text' : 'password'"
                placeholder="留空则回退到 COS_SECRET_KEY"
              >
                <template #append>
                  <IconButton
                    :icon="showTencentKey ? Hide : View"
                    :label="showTencentKey ? '隐藏' : '显示'"
                    desc="切换密钥可见性"
                    :btn-style="eyeBtnStyle"
                    @click="showTencentKey = !showTencentKey"
                  />
                </template>
              </el-input>
            </el-form-item>
            <el-form-item label="地域">
              <el-input
                v-model="ttsForm.tencent_region"
                placeholder="如 ap-guangzhou"
              />
            </el-form-item>
            <el-form-item label="音色">
              <el-select v-model="ttsForm.tencent_voice_type" style="width: 360px">
                <el-option
                  v-for="v in voices"
                  :key="Number(v.key)"
                  :label="v.label"
                  :value="Number(v.key)"
                />
              </el-select>
              <!-- T00388：同步腾讯云 DescribeVoices 官方音色 -->
              <voice-sync-button :provider="ttsForm.provider" @synced="onVoicesSynced" />
            </el-form-item>
            <el-form-item label="音量">
              <el-input-number v-model="ttsForm.tencent_volume" :min="-10" :max="10" />
              <span class="field-tip" style="margin-left: 8px">[-10, 10]，0 为默认</span>
            </el-form-item>
            <el-form-item label="语速">
              <el-input-number v-model="ttsForm.tencent_speed" :min="-2" :max="6" />
              <span class="field-tip" style="margin-left: 8px">[-2, 6]，0 为默认</span>
            </el-form-item>
          </el-form>

          <!-- Kokoro TTS 配置（Apache 2.0 本地离线，免费高质量） -->
          <el-form
            v-else-if="ttsForm.provider === 'kokoro'"
            :model="ttsForm"
            label-width="120px"
            class="config-form"
          >
            <el-alert
              type="success"
              :closable="false"
              style="margin-bottom: 16px"
            >
              Kokoro 是基于 Apache 2.0 开源许可证的本地离线神经网络 TTS（82M 参数），
              完全免费、无需 API Key、不依赖任何云服务、不联网。中文音质自然度
              对标或优于 Edge-TTS。启用前需安装依赖并首次下载模型权重（见部署文档）。
            </el-alert>
            <el-form-item label="语言">
              <el-select v-model="ttsForm.kokoro_lang" style="width: 240px">
                <el-option label="中文普通话 (z)" value="z" />
                <el-option label="美式英语 (a)" value="a" />
                <el-option label="英式英语 (b)" value="b" />
                <el-option label="西班牙语 (e)" value="e" />
                <el-option label="法语 (f)" value="f" />
                <el-option label="印地语 (h)" value="h" />
                <el-option label="意大利语 (i)" value="i" />
                <el-option label="日语 (j)" value="j" />
                <el-option label="巴西葡萄牙语 (p)" value="p" />
              </el-select>
              <div class="field-tip">语言代码须与下方音色匹配（如中文配 zf_*/zm_*）</div>
            </el-form-item>
            <el-form-item label="音色">
              <el-select v-model="ttsForm.kokoro_voice" style="width: 380px">
                <el-option
                  v-for="v in voices"
                  :key="v.key"
                  :label="v.label"
                  :value="v.key"
                />
              </el-select>
              <!-- T00388：本地引擎无官方列表 API，按钮禁用并说明 -->
              <voice-sync-button :provider="ttsForm.provider" @synced="onVoicesSynced" />
            </el-form-item>
            <el-form-item label="语速">
              <el-slider
                v-model="ttsForm.kokoro_speed"
                :min="0.5" :max="2.0" :step="0.05"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">倍率，1.0 为正常，&gt;1 加快，&lt;1 减慢</span>
            </el-form-item>
            <el-form-item label="模型下载">
              <IconButton
                type="warning"
                plain
                :icon="Download"
                :loading="downloadingTts"
                inline-text="下载模型"
                :btn-style="warningActionStyle"
                label="下载模型"
                desc="后台下载本地 TTS 模型权重"
                @click="handleDownloadTtsModels"
              />
              <el-tag
                v-if="ttsDownloadStatus"
                :type="ttsDownloadStatus.status === 'success' ? 'success' : (ttsDownloadStatus.status === 'failed' ? 'danger' : 'info')"
                style="margin-left: 12px"
              >
                {{ ttsDownloadStatus.message }}
                <span v-if="downloadPercent != null">（{{ downloadPercent }}%）</span>
              </el-tag>
              <div class="field-tip">
                首次使用需从 HuggingFace 下载模型权重（中文 ~165MB），之后完全离线。
                若提示未安装 kokoro，请先 <code>pip install kokoro misaki[zh]</code>。
              </div>
            </el-form-item>
          </el-form>

          <!-- Piper TTS 配置（MIT 本地离线，轻量免费） -->
          <el-form
            v-else-if="ttsForm.provider === 'piper'"
            :model="ttsForm"
            label-width="120px"
            class="config-form"
          >
            <el-alert
              type="success"
              :closable="false"
              style="margin-bottom: 16px"
            >
              Piper 是基于 MIT 开源许可证的本地离线轻量 TTS，完全免费、无需 API Key、
              不联网。模型仅 40-100MB，CPU 实时因子 &lt;0.2，适合资源受限设备部署。
              启用前需安装 piper-tts 并下载语音模型（.onnx + .onnx.json）。
            </el-alert>
            <el-form-item label="音色模型">
              <el-select v-model="ttsForm.piper_voice" style="width: 360px">
                <el-option
                  v-for="v in voices"
                  :key="v.key"
                  :label="v.label"
                  :value="v.key"
                />
              </el-select>
              <!-- T00388：本地引擎无官方列表 API，按钮禁用并说明 -->
              <voice-sync-button :provider="ttsForm.provider" @synced="onVoicesSynced" />
              <div class="field-tip">
                也可点击下方「下载模型」按钮在后台自动拉取（无需登录服务器）
              </div>
            </el-form-item>
            <el-form-item label="模型目录">
              <el-input
                v-model="ttsForm.piper_voice_dir"
                placeholder="./models/piper"
              />
              <div class="field-tip">
                存放 {音色}.onnx 与 {音色}.onnx.json 的目录（相对/绝对路径皆可）
              </div>
            </el-form-item>
            <el-form-item label="语速">
              <el-slider
                v-model="ttsForm.piper_length_scale"
                :min="0.5" :max="2.0" :step="0.05"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">length_scale，1.0 正常，&gt;1 变慢，&lt;1 变快</span>
            </el-form-item>
            <el-form-item label="音量">
              <el-slider
                v-model="ttsForm.piper_volume"
                :min="0" :max="1" :step="0.05"
                show-input
                style="max-width: 500px"
              />
            </el-form-item>
            <el-form-item label="自然度">
              <el-slider
                v-model="ttsForm.piper_noise_scale"
                :min="0" :max="1" :step="0.01"
                show-input
                style="max-width: 500px"
              />
              <span class="field-tip">noise_scale，影响音色随机性/自然度</span>
            </el-form-item>
            <el-form-item label="模型下载">
              <IconButton
                type="warning"
                plain
                :icon="Download"
                :loading="downloadingTts"
                inline-text="下载模型"
                :btn-style="warningActionStyle"
                label="下载模型"
                desc="后台下载本地 TTS 模型权重"
                @click="handleDownloadTtsModels"
              />
              <el-tag
                v-if="ttsDownloadStatus"
                :type="ttsDownloadStatus.status === 'success' ? 'success' : (ttsDownloadStatus.status === 'failed' ? 'danger' : 'info')"
                style="margin-left: 12px"
              >
                {{ ttsDownloadStatus.message }}
                <span v-if="downloadPercent != null">（{{ downloadPercent }}%）</span>
              </el-tag>
              <div class="field-tip">
                下载 .onnx + .onnx.json 到上方「模型目录」。支持 HF_ENDPOINT 镜像（如
                https://hf-mirror.com）以适配网络受限环境。
              </div>
            </el-form-item>
          </el-form>

          <!-- 试音区域（三套 Provider 共用） -->
          <div class="preview-section">
            <div class="preset-section" style="border-bottom: none; padding-bottom: 0; margin-bottom: 12px;">
              <span class="section-label">风格预设：</span>
              <el-button-group>
                <IconButton
                  v-for="p in currentTtsPresets"
                  :key="p.name"
                  size="small"
                  plain
                  :icon="ArrowRight"
                  :label="p.name"
                  :inline-text="p.name"
                  :btn-style="ttsPresetStyle(p.name)"
                  desc="应用该风格预设参数"
                  @click="applyTtsPreset(p)"
                />
              </el-button-group>
              <span class="field-tip" style="margin-left: 12px;">点击预设一键填入参数，然后试音</span>
            </div>
            <el-form label-width="120px" class="config-form">
              <el-form-item label="试音文本">
                <el-input
                  v-model="previewText"
                  type="textarea"
                  :rows="2"
                  placeholder="输入试音文本"
                  style="max-width: 500px"
                />
              </el-form-item>
              <el-form-item>
                <IconButton
                  type="primary"
                  plain
                  :icon="VideoPlay"
                  :loading="previewing"
                  inline-text="试音"
                  :btn-style="primaryOutlineStyle"
                  label="试音"
                  desc="用当前 TTS 参数合成试听音频"
                  @click="handlePreviewTTS"
                />
                <audio
                  v-if="previewAudioUrl"
                  :src="previewAudioUrl"
                  controls
                  style="margin-left: 12px; height: 36px; vertical-align: middle;"
                />
              </el-form-item>
            </el-form>
          </div>

          <!-- 测试连接（三套 Provider 共用） -->
          <el-form
            :model="ttsForm"
            label-width="120px"
            class="config-form"
            style="margin-top: 16px; border-top: 1px solid var(--el-border-color); padding-top: 16px;"
          >
            <el-form-item>
              <IconButton
                type="primary"
                plain
                :icon="Connection"
                :loading="testingTts"
                inline-text="测试连接"
                :btn-style="primaryOutlineStyle"
                label="测试连接"
                desc="测试 TTS 连接是否正常"
                @click="handleTestTTS"
              />
              <!-- T02919：TTS 凭据的唯一清除通道（保存时留空＝不修改） -->
              <IconButton
                v-if="['aliyun', 'tencent'].includes(ttsForm.provider)"
                :icon="Delete"
                :loading="clearingScope === 'tts'"
                :disabled="!configReady"
                inline-text="清除 TTS 凭证"
                :btn-style="dangerActionStyle"
                label="清除 TTS 凭证"
                desc="删除已保存的阿里云/腾讯云凭据（回退 .env 默认值）"
                @click="handleResetConfig('tts')"
              />
              <el-tag
                v-if="ttsTestResult"
                :type="ttsTestResult.success ? 'success' : 'danger'"
                style="margin-left: 12px"
              >
                {{ ttsTestResult.message }}
              </el-tag>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>

      <!-- 图片模型（T00730：频道图标 AI 生成服务） -->
      <el-tab-pane label="图片模型" name="image">
        <el-card shadow="never">
          <el-form :model="imageForm" label-width="120px" class="config-form">
            <el-form-item label="API Key">
              <el-input
                v-model="imageForm.api_key"
                type="password"
                show-password
                placeholder="图像生成服务 API Key（留空沿用已保存值）"
              />
              <div class="field-tip">
                清空这一栏并保存不会删除已保存的 Key（留空＝不修改）；要作废请点下方「清除图片 Key」
              </div>
            </el-form-item>
            <el-form-item label="API Base URL">
              <el-input v-model="imageForm.base_url" placeholder="OpenAI 兼容 API 地址（如 https://apihub.agnes-ai.com/v1）" />
            </el-form-item>
            <el-form-item label="模型">
              <el-input v-model="imageForm.model" placeholder="如 agnes-image-2.5-flash" />
            </el-form-item>
            <el-form-item label="连接测试">
              <IconButton
                :icon="Connection"
                :loading="testingImage"
                inline-text="测试连接"
                :btn-style="primaryOutlineStyle"
                label="测试连接"
                desc="测试图片生成服务连接是否正常"
                @click="handleTestImage"
              />
              <!-- T02919：图片 Key 的唯一清除通道（保存时留空＝不修改） -->
              <IconButton
                :icon="Delete"
                :loading="clearingScope === 'image'"
                :disabled="!configReady"
                inline-text="清除图片 Key"
                :btn-style="dangerActionStyle"
                label="清除图片 Key"
                desc="删除已保存的图片生成 API Key（回退 .env 默认值）"
                @click="handleResetConfig('image')"
              />
              <el-tag
                v-if="imageTestResult"
                :type="imageTestResult.ok ? 'success' : 'danger'"
                style="margin-left: 12px"
              >
                {{ imageTestResult.message }}
              </el-tag>
              <div class="field-tip" style="width: 100%; margin-top: 4px;">
                用于「频道管理 → 编辑频道 → 频道图标」的 AI 生成；测试为轻量探测，不消耗生成配额
              </div>
            </el-form-item>
          </el-form>
        </el-card>
      </el-tab-pane>

      <!-- 用量统计 -->
      <el-tab-pane label="用量统计" name="usage">
        <el-card shadow="never" v-loading="usageLoading">
          <el-alert
            v-if="usageError"
            data-guide="ai-usage-error"
            type="error"
            :closable="false"
            show-icon
            title="用量统计加载失败"
            style="margin-bottom: 16px;"
          >
            <template #default>
              <div class="usage-error-body">
                <span>{{ usageError }}</span>
                <el-button link type="primary" @click="loadUsage">重试</el-button>
              </div>
            </template>
          </el-alert>
          <!-- 今日数据卡片 -->
          <div class="usage-cards">
            <div class="usage-card">
              <div class="usage-value">{{ todayUsage.llm_calls }}</div>
              <div class="usage-label">LLM 调用次数</div>
            </div>
            <div class="usage-card">
              <div class="usage-value">{{ todayUsage.llm_tokens }}</div>
              <div class="usage-label">LLM Token 消耗</div>
            </div>
            <div class="usage-card">
              <div class="usage-value">{{ todayUsage.tts_calls }}</div>
              <div class="usage-label">TTS 调用次数</div>
            </div>
            <div class="usage-card">
              <div class="usage-value">{{ todayUsage.tts_chars }}</div>
              <div class="usage-label">TTS 合成字符</div>
            </div>
            <div class="usage-card highlight">
              <div class="usage-value">${{ todayUsage.cost_usd.toFixed(4) }}</div>
              <div class="usage-label">今日费用</div>
            </div>
          </div>

          <!-- 7 天趋势表 -->
          <el-table :data="usageTrend" stripe style="margin-top: 24px">
            <el-table-column prop="date" label="日期" width="130" />
            <el-table-column prop="llm_calls" label="LLM 调用" width="100" />
            <el-table-column prop="llm_tokens" label="LLM Token" width="120" />
            <el-table-column prop="tts_calls" label="TTS 调用" width="100" />
            <el-table-column prop="tts_chars" label="TTS 字符" width="120" />
            <el-table-column label="费用 (USD)" width="120">
              <template #default="{ row }">
                ${{ row.cost_usd.toFixed(4) }}
              </template>
            </el-table-column>
            <template #empty><el-empty description="暂无用量数据" :image-size="80" /></template>
          </el-table>
        </el-card>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useDraft } from '../../composables/useDraft'
import DraftRestoredBanner from '../../components/DraftRestoredBanner.vue'
import { useConfigLoad } from '../../composables/useConfigLoad'
import { useRoute, useRouter } from 'vue-router'

import { ElMessage, notifyErrorOnce } from '../../utils/message'
import { dangerConfirm } from '../../utils/dangerConfirm'
import { Check, Refresh, RefreshLeft, Delete, Hide, View, Connection, Download, ArrowRight, VideoPlay } from '@element-plus/icons-vue'
import api from '../../api'
import {
  buildSyncNotices,
  describeRateFactor,
  estimateRateFactor,
  parseDuration,
  parseRate,
  supportsRateSync,
} from '../../utils/calculatorSync'
// T00388：TTS 音色官方同步按钮（音色组合 + 各引擎音色下拉右侧）
import VoiceSyncButton from '../../components/VoiceSyncButton.vue'

const route = useRoute()
const router = useRouter()

const activeTab = ref('llm')
const saving = ref(false)
const loading = ref(false)

// 页面内动作按钮配色：浅色主题用深字浅底，暗色主题由 tag token 自动反相。
// 仅在本页生效，避免改动全局 IconButton 的既有页面观感。
const saveBtnStyle = {
  background: 'var(--solid-primary)',
  borderColor: 'var(--solid-primary)',
  color: 'var(--on-solid)',
}
const primaryOutlineStyle = {
  background: 'var(--color-bg-card)',
  borderColor: 'var(--color-primary-dark)',
  color: 'var(--text-success-strong)',
}
const neutralActionStyle = {
  background: 'var(--color-bg-card)',
  borderColor: 'var(--color-border)',
  color: 'var(--color-text-primary)',
}
const warningActionStyle = {
  background: 'var(--tag-warning-bg)',
  borderColor: 'var(--tag-warning-border)',
  color: 'var(--tag-warning-fg)',
}
const dangerActionStyle = {
  background: 'var(--tag-danger-bg)',
  borderColor: 'var(--tag-danger-border)',
  color: 'var(--tag-danger-fg)',
  marginLeft: '12px',
}
const eyeBtnStyle = { color: 'var(--color-text-primary)' }

// LLM 配置
const llmForm = ref({
  api_key: '',
  base_url: '',
  model: '',
  timeout_sec: 30,
  // 问答超时（FR-UX-701 / T02515）：与后端 LLM_CHAT_TIMEOUT_SEC 默认值保持一致。
  // 必须在这里声明：llmForm 整体就是 PUT /ai/config 的 llm 段，缺键时后端按 body 默认值写库
  chat_timeout_sec: 120,
  retry_attempts: 3,
  target_duration_sec: 600,
  segment_gap_sec: 0.5,
  llm_max_script_segments: 10,
})
// T00828：断点续录——LLM 主配置表单（api_key 敏感字段不落盘）
const {
  apply: applyDraft,
  peek: peekDraft,
  track: trackDraft,
  commit: commitDraft,
  discard: discardLlMDraft,
} = useDraft('ai-config-llm')
const enableDraft = trackDraft(llmForm, { excludePaths: ['api_key'] })
const showLlmKey = ref(false)

// 图片生成配置（T00730：频道图标 AI 生成服务，OpenAI 兼容接口）
const imageForm = ref({ api_key: '', base_url: '', model: '' })
const testingImage = ref(false)
const imageTestResult = ref(null)
const testingLlm = ref(false)
const llmTestResult = ref(null)
const selectedPreset = ref('')
const presets = ref([])
// 每个预设独立保存的配置（API Key 脱敏），结构：{preset_key: {api_key, base_url, model}}
const presetConfigs = ref({})
// T02919：清除是按页签的显式动作（llm/tts/image），不是「留空即删除」
const clearingScope = ref('')
// 拉取可用模型列表：加载态 / 模型下拉选项
const fetchingModels = ref(false)
const modelList = ref([])

// TTS 配置（覆盖阿里云/Edge-TTS/腾讯云三套字段）
const ttsForm = ref({
  provider: 'aliyun',
  // 阿里云 NLS
  api_key: '',
  appkey: '',
  voice: 'xiaoyun',
  sample_rate: 44100,
  format: 'mp3',
  timeout_sec: 60,
  retry_attempts: 3,
  // 阿里云 TTS 音量/语速/基频（NLS tts_request 参数）
  aliyun_volume: 50,
  aliyun_speech_rate: 0,
  aliyun_pitch_rate: 0,
  // Edge-TTS
  edge_voice: 'zh-CN-XiaoxiaoNeural',
  edge_rate: '',
  edge_volume: '',
  edge_pitch: '',
  // 腾讯云 TTS
  tencent_secret_id: '',
  tencent_secret_key: '',
  tencent_region: 'ap-guangzhou',
  tencent_voice_type: 101011,
  tencent_volume: 0,
  tencent_speed: 0,
  // Kokoro TTS（本地离线，免费高质量）
  kokoro_lang: 'z',
  kokoro_voice: 'zf_xiaoxiao',
  kokoro_speed: 1.0,
  // Piper TTS（本地离线，轻量免费）
  piper_voice: 'zh_CN-huayan-medium',
  piper_voice_dir: './models/piper',
  piper_length_scale: 1.0,
  piper_volume: 0.5,
  piper_noise_scale: 0.667,
  // TTS 交叉音色（段落间轮流换声，避免同质化）
  // voices 按 provider 维度存音色 key 列表；strategy: round_robin/random/interval
  cross_voice: {
    enabled: false,
    strategy: 'round_robin',
    interval: 2,
    voices: {},
  },
})
const showTtsKey = ref(false)
const showTtsAppkey = ref(false)
const showTencentId = ref(false)
const showTencentKey = ref(false)
const testingTts = ref(false)
const ttsTestResult = ref(null)
const voices = ref([])

// 成品输出档位（码率+采样率套餐，T01871）：后端只读接口返回，本页不写回
const audioProfile = ref(null)

// T01834：TTS / 图片生成表单同样断点续录（凭证字段一律不落盘 localStorage）
const draftTts = useDraft('ai-config-tts')
const enableDraftTts = draftTts.track(ttsForm, {
  excludePaths: ['api_key', 'appkey', 'tencent_secret_id', 'tencent_secret_key'],
})
const draftImage = useDraft('ai-config-image')
const enableDraftImage = draftImage.track(imageForm, { excludePaths: ['api_key'] })

// T02487（FR-UX-104）：配置加载失败 → 页内错误态 + 重试 + 禁用保存/恢复初始配置，草稿默认不恢复
const cfgLoad = useConfigLoad(loadConfig)
const configReady = cfgLoad.isReady
const configError = cfgLoad.isError
const configErrorMsg = cfgLoad.errorMessage
const configRetrying = cfgLoad.retrying
const draftBlocked = ref(false)
const draftNotice = ref(0)

// T02898（复用 INT-UX-04 口径）：请求成功 ≠ 屏上这几个值是库里存的。
// get_config_for_frontend 对取不到的字段回落到 Settings(.env)，旧响应里
// 「表是空的」与「表里有记录」长得一模一样；管理员在这种页面上点保存，
// 会把 .env 的旧值静默固化进库。loaded=false 禁存，fallback_fields 按路径点名来源。
const provenance = ref({ loaded: null, load_error: null, updated_at: null, fallback_fields: [] })
const valuesNotLoaded = computed(() => provenance.value.loaded === false)
const updatedAtText = computed(() => (provenance.value.updated_at || '').replace('T', ' '))
// 路径 → 可读标签：不为 40+ 字段维护字典（会与后端字段一起漂移），
// 按段名翻译、字段名原样保留，仍然逐项点名（如 LLM · api_key）。
const sectionLabels = { llm: 'LLM', tts: 'TTS', image: '图片生成' }
function fallbackLabel(path) {
  const [section, ...rest] = String(path).split('.')
  if (!rest.length || !sectionLabels[section]) return String(path)
  return `${sectionLabels[section]} · ${rest.join('.')}`
}
const fallbackNote = computed(() => {
  const fields = provenance.value.fallback_fields || []
  if (!fields.length) return ''
  return `以下字段的值来自环境变量回落，库里并未保存：${fields.map(fallbackLabel).join('、')}`
})

function restoreDrafts() {
  const llmRestored = applyDraft(llmForm)
  enableDraft()
  const ttsRestored = draftTts.apply(ttsForm)
  enableDraftTts()
  const imageRestored = draftImage.apply(imageForm)
  enableDraftImage()
  // 三段是同一页的三个草稿，横幅只报一个总数
  draftNotice.value =
    (llmRestored?.changed ?? 0) + (ttsRestored?.changed ?? 0) + (imageRestored?.changed ?? 0)
}

function keepLocalDraft() {
  draftNotice.value = 0
}

async function discardLocalDraft() {
  await Promise.all([
    discardLlMDraft(llmForm),
    draftTts.discard(ttsForm),
    draftImage.discard(imageForm),
  ])
  draftNotice.value = 0
  ElMessage.info('已丢弃本地草稿，表单已恢复为服务器值')
}

function hasAnyDraft() {
  return Boolean(peekDraft() || draftTts.peek() || draftImage.peek())
}

async function retryLoad() {
  const ok = await cfgLoad.retry()
  if (ok) {
    draftBlocked.value = false
    restoreDrafts()
    // 首次加载失败时保留了计算器 query；重试成功后再应用，避免同步值落在空表单上。
    applyCalculatorParams()
  } else {
    draftBlocked.value = hasAnyDraft()
  }
}

// TTS Provider 选项
const ttsProviders = [
  { key: 'aliyun', label: '阿里云 NLS（付费，需 API Key）' },
  { key: 'edge', label: 'Edge-TTS（免费，微软神经网络音色）' },
  { key: 'tencent', label: '腾讯云 TTS（付费，可复用 COS 凭证）' },
  { key: 'kokoro', label: 'Kokoro（免费开源，本地离线神经网络）' },
  { key: 'piper', label: 'Piper（免费开源，本地离线轻量）' },
]

// TTS 风格预设：按 provider 提供不同的参数组合
// 每组预设覆盖该 provider 支持的音量/语速/基频参数
// 预设名 → 配色（同名预设跨 provider 固定同色，配合内联名称便于一眼区分，T01625）
// 不用 el-button 的 type 色系：本项目主题把 success/warning/info 定义成粉彩值
// （variables.scss:18-21），plain 态下文字色即该浅色，实测对比度过低看不清，故显式给深色文字 + 浅底。
const TTS_PRESET_COLORS = {
  标准: { accent: '#2D6B5F', tint: '#E3F3EE' },
  沉稳新闻: { accent: '#4A5568', tint: '#EEF1F6' },
  活泼播报: { accent: '#8A5A00', tint: '#FFF3DC' },
  柔和轻语: { accent: '#6B46C1', tint: '#F1EAFC' },
}
function ttsPresetStyle(name) {
  const c = TTS_PRESET_COLORS[name] || { accent: '#718096', tint: '#F2F4F7' }
  return { color: c.accent, background: c.tint, borderColor: c.accent }
}
const ttsPresets = {
  edge: [
    { name: '标准', rate: 0, volume: 0, pitch: 0 },
    { name: '沉稳新闻', rate: -10, volume: 0, pitch: -3 },
    { name: '活泼播报', rate: 10, volume: 10, pitch: 5 },
    { name: '柔和轻语', rate: -5, volume: -15, pitch: -2 },
  ],
  tencent: [
    { name: '标准', volume: 0, speed: 0 },
    { name: '沉稳新闻', volume: 0, speed: -1 },
    { name: '活泼播报', volume: 2, speed: 1 },
    { name: '柔和轻语', volume: -3, speed: -1 },
  ],
  aliyun: [
    { name: '标准', volume: 50, speech_rate: 0, pitch_rate: 0 },
    { name: '沉稳新闻', volume: 50, speech_rate: -100, pitch_rate: -50 },
    { name: '活泼播报', volume: 60, speech_rate: 100, pitch_rate: 50 },
    { name: '柔和轻语', volume: 40, speech_rate: -50, pitch_rate: -30 },
  ],
  kokoro: [
    { name: '标准', speed: 1.0 },
    { name: '沉稳新闻', speed: 0.9 },
    { name: '活泼播报', speed: 1.15 },
    { name: '柔和轻语', speed: 0.85 },
  ],
  piper: [
    { name: '标准', length_scale: 1.0 },
    { name: '沉稳新闻', length_scale: 1.1 },
    { name: '活泼播报', length_scale: 0.9 },
    { name: '柔和轻语', length_scale: 1.05 },
  ],
}

// 当前 provider 对应的预设列表
const currentTtsPresets = computed(() => ttsPresets[ttsForm.value.provider] || [])

// 交叉音色：当前 provider 选中的音色列表（按 provider 维度隔离存储）
const currentCrossVoiceList = computed({
  get() {
    const cv = ttsForm.value.cross_voice
    return (cv && cv.voices && cv.voices[ttsForm.value.provider]) || []
  },
  set(val) {
    if (!ttsForm.value.cross_voice.voices) ttsForm.value.cross_voice.voices = {}
    ttsForm.value.cross_voice.voices[ttsForm.value.provider] = val || []
  },
})
// Piper 为单说话人模型，交叉音色不生效（参数被忽略），给出提示
const crossVoiceDisabledForProvider = computed(
  () => ttsForm.value.provider === 'piper',
)
// 页面展示用的引擎短名（去掉「免费/付费」等括号补充），避免告警里直接露出 provider key
const ttsProviderLabel = computed(() => {
  const p = ttsProviders.find((item) => item.key === ttsForm.value.provider)
  return p ? p.label.replace(/（.*$/, '') : ttsForm.value.provider
})
// 已启用交叉音色但当前引擎可选音色不足 2 个时告警，避免保存后静默 no-op
const crossVoiceInsufficientForProvider = computed(() => {
  if (!ttsForm.value.cross_voice.enabled) return false
  if (ttsForm.value.provider === 'piper') return false
  return (currentCrossVoiceList.value || []).length < 2
})
const crossVoiceWarningDescription = computed(
  () => `已启用交叉音色，但当前引擎「${ttsProviderLabel.value}」下仅选了不足 2 个音色；保存后合成将回退为单音色。请至少选择 2 个音色后再保存。`,
)

// 试音相关状态
const previewText = ref('大家好，欢迎收听今日新闻早报。以下是本期为您精选的头条资讯。')
const previewing = ref(false)
const previewAudioUrl = ref('')

// TTS 模型下载（Kokoro/Piper 本地离线引擎）状态
const downloadingTts = ref(false)
const ttsDownloadStatus = ref(null)
let ttsDownloadTimer = null

// 下载进度百分比（仅下载中展示）
const downloadPercent = computed(() => {
  const s = ttsDownloadStatus.value
  if (s && s.status === 'downloading' && s.progress != null) {
    return Math.round(s.progress * 100)
  }
  return null
})

// 停止进度轮询
function stopDownloadPolling() {
  if (ttsDownloadTimer) {
    clearInterval(ttsDownloadTimer)
    ttsDownloadTimer = null
  }
}

// 触发下载并轮询进度
async function handleDownloadTtsModels() {
  const f = ttsForm.value
  if (f.provider !== 'kokoro' && f.provider !== 'piper') {
    ElMessage.info('该 TTS 引擎无需下载模型')
    return
  }
  downloadingTts.value = true
  ttsDownloadStatus.value = { status: 'downloading', message: '正在启动下载...', progress: 0 }

  const payload = { provider: f.provider }
  if (f.provider === 'kokoro') {
    payload.kokoro_lang = f.kokoro_lang
    payload.kokoro_voice = f.kokoro_voice
  } else {
    payload.piper_voice = f.piper_voice
    payload.piper_voice_dir = f.piper_voice_dir
  }

  try {
    await api.post('/ai/download-tts-models', payload)
  } catch (e) {
    downloadingTts.value = false
    ttsDownloadStatus.value = {
      status: 'failed',
      message: e.response?.data?.message || e.message || '启动下载失败',
    }
    return
  }

  // 启动后轮询状态（2s），直到 success/failed
  stopDownloadPolling()
  ttsDownloadTimer = setInterval(async () => {
    try {
      const st = await api.get('/ai/download-tts-models/status', {
        params: { provider: f.provider },
        silent: true,
      })
      ttsDownloadStatus.value = st
      if (st.status === 'success' || st.status === 'failed') {
        stopDownloadPolling()
        downloadingTts.value = false
        if (st.status === 'success') {
          ElMessage.success('TTS 模型下载完成')
        } else {
          ElMessage.error(st.message || 'TTS 模型下载失败')
        }
      }
    } catch (e) {
      // 轮询静默失败：继续下一次轮询，不阻断用户操作
      if (e.response?.status === 401) {
        stopDownloadPolling()
        downloadingTts.value = false
      }
    }
  }, 2000)
}

// 用量统计
const usageLoading = ref(false)
const usageError = ref('')
const todayUsage = ref({
  llm_calls: 0,
  llm_tokens: 0,
  tts_calls: 0,
  tts_chars: 0,
  cost_usd: 0,
})
const usageTrend = ref([])

// 当前选中的预设（用于显示 API Key 获取链接）
const currentPreset = computed(() =>
  presets.value.find((p) => p.key === selectedPreset.value)
)

// Edge-TTS 语速百分比（-50 ~ 100，对应 0.5x ~ 2.0x）
// 后端 edge_rate 字符串格式 "+50%" / "-10%" / ""
const edgeRatePercent = computed({
  get() {
    const s = (ttsForm.value.edge_rate || '').toString().trim().replace('%', '').replace('+', '')
    const n = parseFloat(s)
    return isNaN(n) ? 0 : n
  },
  set(val) {
    // 0 视为无调整（后端 _normalize_edge_adjustment 会把 0 转为空字符串）
    ttsForm.value.edge_rate = val === 0 ? '' : (val > 0 ? `+${val}%` : `${val}%`)
  }
})

// 字数反算：总字数 = 目标时长 × 210 × 倍率 / 60。
// 倍率只取当前服务商真实可解释的字段：非 Edge 时不再拿残留 edge_rate 冒充。
const estimatedRateFactor = computed(() =>
  estimateRateFactor(ttsForm.value.provider, {
    edgeRatePercent: edgeRatePercent.value,
    kokoroSpeed: ttsForm.value.kokoro_speed,
  })
)
const rateEstimateBasis = computed(() =>
  describeRateFactor(ttsForm.value.provider, {
    edgeRatePercent: edgeRatePercent.value,
    kokoroSpeed: ttsForm.value.kokoro_speed,
  })
)
const calculatedWords = computed(() => {
  const rate = estimatedRateFactor.value
  return Math.round(llmForm.value.target_duration_sec * 210 * rate / 60)
})

// 段数：clamp(round((总字数 - 145) / 350), 3, 6)
const calculatedSegments = computed(() => {
  const body = Math.max(300, calculatedWords.value - 145)
  return Math.max(3, Math.min(6, Math.round(body / 350)))
})

// 每段字数
const calculatedWordsPerSeg = computed(() => {
  const body = Math.max(300, calculatedWords.value - 145)
  return Math.max(200, Math.round(body / calculatedSegments.value))
})

// 加载配置
async function loadConfig() {
  loading.value = true
  try {
    const [configData, presetData] = await Promise.all([
      api.get('/ai/config'),
      api.get('/ai/presets'),
    ])
    // 档位是只读展示，取不到不该影响配置页主流程
    try {
      audioProfile.value = await api.get('/ai/audio-profile')
    } catch (e) {
      audioProfile.value = null
    }
    // 来源信息不进 form：llm/tts/image 只取业务段，元数据单独留在 provenance
    const { loaded, load_error, updated_at, fallback_fields, ...configValues } = configData || {}
    provenance.value = {
      loaded: loaded ?? null,
      load_error: load_error ?? null,
      updated_at: updated_at ?? null,
      fallback_fields: fallback_fields || [],
    }
    // 填充 LLM 配置
    if (configValues.llm) {
      Object.assign(llmForm.value, configValues.llm)
      // 加载每个预设独立保存的配置（API Key 脱敏）
      presetConfigs.value = configValues.llm.preset_configs || {}
      // 优先使用后端根据 base_url 反向匹配的 selected_preset
      if (configValues.llm.selected_preset) {
        selectedPreset.value = configValues.llm.selected_preset
      }
    }
    // 填充 TTS 配置
    if (configValues.tts) {
      Object.assign(ttsForm.value, configValues.tts)
    }
    // 填充图片生成配置（T00730）
    if (configValues.image) {
      Object.assign(imageForm.value, configValues.image)
    }
    presets.value = presetData || []
    // T02487：把 config 原样返回给 useConfigLoad，作为「确实拿到配置」的判据
    // 音色列表按当前 provider 加载（不同 provider 音色 ID 体系不同）
    await loadVoices(ttsForm.value.provider)
    // 兜底：后端未返回 selected_preset 时根据 base_url 自动匹配
    if (!selectedPreset.value && llmForm.value.base_url) {
      const matched = presets.value.find((p) => p.base_url === llmForm.value.base_url)
      if (matched) selectedPreset.value = matched.key
    }
    return configData ?? null
  } finally {
    loading.value = false
  }
}

// 按 provider 加载音色列表
async function loadVoices(provider) {
  try {
    voices.value = await api.get('/ai/voices', { params: { provider } }) || []
  } catch (e) {
    voices.value = []
  }
}

/**
 * T00388：音色同步完成回调（VoiceSyncButton 触发）
 * @param {Array|null} items - 同步返回的 [{key,label}]；null 表示已重置，需重新拉内置清单
 */
async function onVoicesSynced(items) {
  if (Array.isArray(items)) {
    voices.value = items
  } else {
    await loadVoices(ttsForm.value.provider)
  }
  // 已保存音色若不在新列表中，仅影响展示名；不做静默改动，避免误改用户配置
}

// 切换 TTS Provider：重新加载音色列表并清空测试结果
async function handleProviderChange(provider) {
  ttsTestResult.value = null
  // 清空下载状态与轮询，避免跨引擎显示错误状态
  stopDownloadPolling()
  downloadingTts.value = false
  ttsDownloadStatus.value = null
  // 清空试音音频，避免切换 provider 后播放上一个引擎的音频
  if (previewAudioUrl.value) {
    URL.revokeObjectURL(previewAudioUrl.value)
    previewAudioUrl.value = ''
  }
  await loadVoices(provider)
}

// 应用预设：切换预设时返显之前保存的配置（API Key/Base URL/Model）
function applyPreset(key) {
  const preset = presets.value.find((p) => p.key === key)
  if (!preset) return
  // F5：换了地址/模型，上一次连接测试的结论不再适用于当前表单
  llmTestResult.value = null
  selectedPreset.value = key
  // 优先使用该预设之前保存的配置，未保存过则用预设默认值
  const saved = presetConfigs.value[key]
  if (saved) {
    llmForm.value.api_key = saved.api_key || ''
    llmForm.value.base_url = saved.base_url || preset.base_url
    llmForm.value.model = saved.model || preset.model
  } else {
    // 未保存过的预设：清空 API Key，使用预设默认 base_url 和 model
    llmForm.value.api_key = ''
    llmForm.value.base_url = preset.base_url
    llmForm.value.model = preset.model
  }
}

// 保存配置
async function handleSave() {
  if (!configReady.value) {
    ElMessage.error('AI 配置未加载成功，已禁止保存（会用表单默认值覆盖线上配置）')
    return
  }
  if (valuesNotLoaded.value) {
    ElMessage.error(`AI 配置表读取失败（${provenance.value.load_error || '原因未知'}），已禁止保存`)
    return
  }
  saving.value = true
  try {
    await api.put('/ai/config', {
      llm: llmForm.value,
      tts: ttsForm.value,
      selected_preset: selectedPreset.value,
      image: imageForm.value,
    })
    ElMessage.success('配置已保存并热更新')
    // F5：保存后配置来源已变，旧测试标签必须清掉
    llmTestResult.value = null
    commitDraft()
    draftTts.commit()
    draftImage.commit()
    draftNotice.value = 0
    // 保存后重新加载配置，刷新 presetConfigs 中的脱敏值
    await cfgLoad.load()
    saving.value = false
  } catch (e) {
    // 拦截器已弹出错误提示；兜底重置保存按钮 loading 态，避免界面卡死
    saving.value = false
  } finally {
    loading.value = false
  }
}

// 图片服务连接测试（T00730）：透传表单值；Key 为脱敏值时不回传（后端回退已保存配置）
async function handleTestImage() {
  testingImage.value = true
  imageTestResult.value = null
  try {
    const key = imageForm.value.api_key || ''
    const data = await api.post('/ai/test-image', {
      base_url: imageForm.value.base_url || '',
      api_key: key.startsWith('****') ? '' : key,
      model: imageForm.value.model || '',
    })
    imageTestResult.value = data || { ok: false, message: '无返回' }
  } catch {
    // 拦截器已弹出错误提示；此处兜底展示失败标签
    imageTestResult.value = { ok: false, message: '请求失败（详见错误提示）' }
  } finally {
    testingImage.value = false
  }
}

// T02919：清除已保存的配置/凭证。**唯一**的清除通道——保存时留空永远不删除
// （前端会把脱敏值折算成空串回传，当成删除会在只改 base_url 时抹掉线上密钥）。
const CLEAR_META = {
  llm: {
    title: '恢复 LLM 初始配置',
    target: '当前 LLM 配置与全部预设',
    scope: ['LLM API Key / Base URL / Model', '各预设里单独保存的 Key 与参数'],
    success: 'LLM 配置已清除，回退到 .env 默认值',
  },
  tts: {
    title: '清除 TTS 凭证',
    target: '已保存的 TTS 凭据',
    scope: ['阿里云 AccessToken / AppKey', '腾讯云 SecretId / SecretKey'],
    success: 'TTS 凭证已清除，回退到 .env 默认值',
  },
  image: {
    title: '清除图片生成 Key',
    target: '已保存的图片生成 API Key',
    scope: ['仅清 API Key，Base URL / 模型保留', '清除后回退到 .env 默认值'],
    success: '图片生成 Key 已清除，回退到 .env 默认值',
  },
}

async function handleResetConfig(scope = 'llm') {
  if (!configReady.value) {
    ElMessage.error('AI 配置未加载成功，已禁止清除（避免在未知状态下清空线上配置）')
    return
  }
  const meta = CLEAR_META[scope]
  const ok = await dangerConfirm({
    action: meta.title,
    target: meta.target,
    scope: meta.scope,
    confirmLabel: scope === 'llm' ? '确认恢复' : '确认清除',
  })
  if (!ok) return

  clearingScope.value = scope
  try {
    const data = await api.post(`/ai/reset-config?scope=${scope}`)
    // 用后端返回的清除后配置刷新表单（脱敏；无 .env 回落时为空）
    if (scope === 'llm' && data?.llm) {
      llmForm.value.api_key = data.llm.api_key || ''
      llmForm.value.base_url = data.llm.base_url || ''
      llmForm.value.model = data.llm.model || ''
      presetConfigs.value = {}
      selectedPreset.value = ''
      llmTestResult.value = null
    }
    if (scope === 'tts' && data?.tts) {
      ttsForm.value.api_key = data.tts.api_key || ''
      ttsForm.value.appkey = data.tts.appkey || ''
      ttsForm.value.tencent_secret_id = data.tts.tencent_secret_id || ''
      ttsForm.value.tencent_secret_key = data.tts.tencent_secret_key || ''
      ttsTestResult.value = null
    }
    if (scope === 'image' && data?.image) {
      imageForm.value.api_key = data.image.api_key || ''
      imageTestResult.value = null
    }
    ElMessage.success(meta.success)
  } catch {
    // 失败提示由请求拦截器统一给出；这里只保证按钮不卡在 loading
  } finally {
    clearingScope.value = ''
  }
}

// 拉取可用模型列表：透传当前表单 base_url/api_key，成功后回填下拉选项
async function handleFetchModels() {
  fetchingModels.value = true
  try {
    // api_key 为空或为脱敏值时不回传明文，由后端回退到已保存配置解析
    const data = await api.post('/ai/models', {
      base_url: llmForm.value.base_url || '',
      api_key: llmForm.value.api_key || '',
    })
    modelList.value = data?.models || []
    // 拉取失败或空列表：后端 message 已含可读原因，直接提示即可
    if (data?.success && modelList.value.length === 0) {
      ElMessage.info('该账户暂无可用模型')
    }
  } catch (e) {
    modelList.value = []
    // 拦截器已弹出后端 message；未带标记的错误（本地抛出）才由这里兜底
    notifyErrorOnce(e, '获取模型列表失败')
  } finally {
    fetchingModels.value = false
  }
}

// 测试 LLM 连接
async function handleTestLLM() {
  testingLlm.value = true
  llmTestResult.value = null
  try {
    const data = await api.post('/ai/test-llm', {
      base_url: llmForm.value.base_url,
      api_key: llmForm.value.api_key,
      model: llmForm.value.model,
    })
    llmTestResult.value = data
    testingLlm.value = false
  } finally {
    loading.value = false
  }
}

// 测试 TTS 连接（按 provider 传递对应字段）
async function handleTestTTS() {
  testingTts.value = true
  ttsTestResult.value = null
  try {
    const f = ttsForm.value
    const payload = { provider: f.provider }
    // 按 provider 附加对应字段，避免传无关字段干扰
    if (f.provider === 'aliyun') {
      payload.api_key = f.api_key
      payload.appkey = f.appkey
    } else if (f.provider === 'edge') {
      payload.edge_voice = f.edge_voice
    } else if (f.provider === 'tencent') {
      payload.tencent_secret_id = f.tencent_secret_id
      payload.tencent_secret_key = f.tencent_secret_key
      payload.tencent_region = f.tencent_region
      payload.tencent_voice_type = f.tencent_voice_type
    } else if (f.provider === 'kokoro') {
      payload.kokoro_lang = f.kokoro_lang
      payload.kokoro_voice = f.kokoro_voice
    } else if (f.provider === 'piper') {
      payload.piper_voice = f.piper_voice
      payload.piper_voice_dir = f.piper_voice_dir
    }
    const data = await api.post('/ai/test-tts', payload)
    ttsTestResult.value = data
    testingTts.value = false
  } catch (e) {
    ttsTestResult.value = { success: false, message: e.response?.data?.message || e.message || '连接测试失败' }
    testingTts.value = false
  } finally {
    loading.value = false
  }
}

// 应用 TTS 风格预设：按当前 provider 将预设参数填入表单
function applyTtsPreset(preset) {
  const f = ttsForm.value
  if (f.provider === 'edge') {
    // Edge-TTS rate/volume/pitch 为百分比字符串，0 视为无调整（空字符串）
    f.edge_rate = preset.rate === 0 ? '' : (preset.rate > 0 ? `+${preset.rate}%` : `${preset.rate}%`)
    f.edge_volume = preset.volume === 0 ? '' : (preset.volume > 0 ? `+${preset.volume}%` : `${preset.volume}%`)
    f.edge_pitch = preset.pitch === 0 ? '' : (preset.pitch > 0 ? `+${preset.pitch}Hz` : `${preset.pitch}Hz`)
  } else if (f.provider === 'tencent') {
    f.tencent_volume = preset.volume
    f.tencent_speed = preset.speed
  } else if (f.provider === 'aliyun') {
    f.aliyun_volume = preset.volume
    f.aliyun_speech_rate = preset.speech_rate
    f.aliyun_pitch_rate = preset.pitch_rate
  } else if (f.provider === 'kokoro') {
    f.kokoro_speed = preset.speed
  } else if (f.provider === 'piper') {
    f.piper_length_scale = preset.length_scale
  }
  ElMessage.success(`已应用「${preset.name}」预设，点击试音听效果`)
}

// 试音：用当前表单参数合成测试文本，返回音频后播放
async function handlePreviewTTS() {
  if (!previewText.value.trim()) {
    ElMessage.warning('请输入试音文本')
    return
  }
  previewing.value = true
  // 清空旧音频 URL，避免播放上一次的音频
  if (previewAudioUrl.value) {
    URL.revokeObjectURL(previewAudioUrl.value)
    previewAudioUrl.value = ''
  }
  try {
    const f = ttsForm.value
    const payload = {
      provider: f.provider,
      text: previewText.value,
    }
    // 按 provider 附加当前表单参数，使试音使用未保存的临时值
    if (f.provider === 'aliyun') {
      payload.aliyun_api_key = f.api_key
      payload.aliyun_appkey = f.appkey
      payload.aliyun_voice = f.voice
      payload.aliyun_volume = f.aliyun_volume
      payload.aliyun_speech_rate = f.aliyun_speech_rate
      payload.aliyun_pitch_rate = f.aliyun_pitch_rate
    } else if (f.provider === 'edge') {
      payload.edge_voice = f.edge_voice
      payload.edge_rate = f.edge_rate
      payload.edge_volume = f.edge_volume
      payload.edge_pitch = f.edge_pitch
    } else if (f.provider === 'tencent') {
      payload.tencent_secret_id = f.tencent_secret_id
      payload.tencent_secret_key = f.tencent_secret_key
      payload.tencent_region = f.tencent_region
      payload.tencent_voice_type = f.tencent_voice_type
      payload.tencent_volume = f.tencent_volume
      payload.tencent_speed = f.tencent_speed
    } else if (f.provider === 'kokoro') {
      payload.kokoro_lang = f.kokoro_lang
      payload.kokoro_voice = f.kokoro_voice
      payload.kokoro_speed = f.kokoro_speed
    } else if (f.provider === 'piper') {
      payload.piper_voice = f.piper_voice
      payload.piper_voice_dir = f.piper_voice_dir
      payload.piper_length_scale = f.piper_length_scale
      payload.piper_volume = f.piper_volume
      payload.piper_noise_scale = f.piper_noise_scale
    }
    const blob = await api.post('/ai/preview-tts', payload, {
      responseType: 'blob',
      timeout: 60000,
      silent: true,
    })
    previewAudioUrl.value = URL.createObjectURL(blob)
    ElMessage.success('试音合成成功')
  } catch (e) {
    // axios blob 错误响应需手动解析 JSON，否则只拿到 Blob 对象无法读取 message
    if (e.response?.data instanceof Blob) {
      try {
        const text = await e.response.data.text()
        const errData = JSON.parse(text)
        ElMessage.error(errData.message || '试音失败')
      } catch {
        ElMessage.error('试音失败')
      }
    } else if (e.response?.status === 401) {
      ElMessage.error('登录已过期，请重新登录')
    } else {
      ElMessage.error(e.message || '试音失败')
    }
  } finally {
    previewing.value = false
  }
}

// 加载用量统计
async function loadUsage() {
  usageLoading.value = true
  usageError.value = ''
  try {
    const data = await api.get('/ai/usage')
    todayUsage.value = data?.today || todayUsage.value
    usageTrend.value = data?.trend || []
  } catch (e) {
    // 页内保留可重试的错误态，不让卡片无限转圈（toast 由 api 拦截器统一弹出）
    usageError.value = e?.response?.data?.message || e?.message || '请求失败'
  } finally {
    usageLoading.value = false
    loading.value = false
  }
}

// 切换 Tab 时加载对应数据
function handleTabChange(tab) {
  if (tab === 'usage' && usageTrend.value.length === 0) {
    loadUsage()
  }
}

// 从参数计算器同步配置：读取 query 中的 duration 和 rate，映射到表单字段
function hasCalculatorParams() {
  return route.query.duration !== undefined || route.query.rate !== undefined
}

function applyCalculatorParams() {
  const { duration, rate } = route.query
  if (!hasCalculatorParams()) return
  const applied = []
  const unsupported = []

  // M2：区间与夹取判定收在 utils/calculatorSync（本页面滑杆范围是后端可存范围的子集，
  // 夹取本身没错，错的是过去**只报「已同步」而不说被夹取了**，用户以为按自己填的值带过去了）
  const d = duration !== undefined ? parseDuration(duration) : null
  if (d) {
    llmForm.value.target_duration_sec = d.value
    applied.push('目标时长')
  }

  const r = rate !== undefined ? parseRate(rate) : null
  const rateSupported = supportsRateSync(ttsForm.value.provider)
  if (r && rateSupported) {
    ttsForm.value.edge_rate = r.edge_rate
    applied.push('语速倍率')
  } else if (r) {
    unsupported.push(
      `语速倍率未同步：参数计算器只支持 Edge-TTS，当前服务商为 ${ttsProviderLabel.value}`,
    )
  }

  // 被夹取的提示只针对真正写入的字段；没写入的语速不能同时报“已调整”。
  const clamped = buildSyncNotices(d, r && rateSupported ? r : null)
  if (applied.length > 0 || unsupported.length > 0 || clamped.length > 0) {
    // M13：计算器只带入这两个字段，不能顺手清掉页面上其他未保存修改
    const draftKept = hasAnyDraft()
    const suffix = draftKept
      ? '；其余未保存修改仍保留为草稿，保存后一并生效'
      : ''
    const parts = []
    if (applied.length > 0) parts.push(`已从参数计算器同步：${applied.join('、')}`)
    if (unsupported.length > 0) parts.push(unsupported.join('；'))
    if (clamped.length > 0) {
      parts.push(`有 ${clamped.length} 项落在本页面可设范围之外，已调整：${clamped.join('；')}`)
    }
    ElMessage({
      type: clamped.length || unsupported.length ? 'warning' : 'info',
      duration: clamped.length || unsupported.length ? 8000 : 3000,
      message: `${parts.join('。')}。请点击保存配置持久化${suffix}`,
    })
  }

  // 清除 query 参数，避免刷新页面时重复应用
  router.replace({ path: route.path })
}

onMounted(async () => {
  // T02487（FR-UX-104）：加载失败时不恢复草稿、不启用持久化，页面进入错误态并禁用保存
  const ok = await cfgLoad.load()
  if (ok) {
    restoreDrafts()
    applyCalculatorParams()
  } else {
    draftBlocked.value = hasAnyDraft()
    // 配置没加载成功时表单没有可信基线，不能写入计算器参数再宣称“已同步”；
    // 保留 query，等用户点页内「重试」成功后再应用。
    if (hasCalculatorParams()) {
      ElMessage.warning('配置加载失败，参数计算器同步值尚未应用；加载成功后将自动应用')
    }
  }
})

onUnmounted(() => {
  stopDownloadPolling()
})
</script>

<style scoped lang="scss">
@use '../../styles/variables.scss' as *;

.ai-config {
  .top-bar {
    display: flex;
    justify-content: flex-end;
    margin-bottom: 16px;
  }

  // 版面与文字色在 styles/global.scss 的 .config-provenance 统一（三页共用）

  .config-tabs {
    :deep(.el-tabs__item) {
      font-size: 15px;
    }
  }

  .preset-section {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    row-gap: 8px;
    margin-bottom: 20px;
    padding-bottom: 16px;
    border-bottom: 1px solid $color-border;

    .section-label {
      font-size: 14px;
      color: $color-text-secondary;
      margin-right: 8px;
    }

    // 重置按钮必须独占右侧，不能挤在「获取 API Key」链接尾部
    .preset-actions {
      display: flex;
      align-items: center;
      margin-left: auto;
    }
  }

  .config-form {
    max-width: 600px;

    // Element Plus 自带的密码显隐眼睛（图片页）默认用占位色，浅底上几乎不可见
    :deep(.el-input__password) {
      color: $color-text-primary;
    }

    .model-picker {
      // 下拉与「拉取可用模型」按钮并排，避免按钮换行撑高表单行
      display: flex;
      align-items: center;
      gap: 8px;
      width: 100%;
    }

    .field-tip {
      font-size: 12px;
      color: $color-text-secondary;
      line-height: 1.5;
      margin-top: 4px;
    }
  }

  .preview-section {
    margin-top: 16px;
    padding: 16px;
    background: $color-bg-card;
    border: 1px solid $color-border;
    border-radius: $radius-md;
  }

  .usage-error-body {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 12px;
  }

  .usage-cards {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
    gap: 16px;
  }

  // 1024 宽度下 5 张卡排成 3+2，高亮卡跨两列把第二行补满，避免右下角留空洞
  @media (max-width: 1100px) {
    .usage-cards {
      grid-template-columns: repeat(3, minmax(0, 1fr));
    }

    .usage-card.highlight {
      grid-column: span 2;
    }
  }

  .usage-card {
    background: $color-bg-card;
    border: 1px solid $color-border;
    border-radius: $radius-md;
    padding: 20px;
    text-align: center;
    transition: box-shadow 0.2s;

    &:hover {
      box-shadow: $shadow-md;
    }

    &.highlight {
      // 白字压深绿实底：浅色端 #2F6F63 ≈ 5.87:1，深色端 #1F6B45 ≈ 6.46:1
      background: linear-gradient(135deg, $solid-primary, $solid-success);
      border-color: $solid-primary;

      .usage-value {
        color: #fff;
      }

      .usage-label {
        color: rgba(255, 255, 255, 0.9);
      }
    }

    .usage-value {
      font-size: 28px;
      font-weight: 700;
      color: $color-primary-dark;
      margin-bottom: 8px;
    }

    .usage-label {
      font-size: 13px;
      color: $color-text-secondary;
    }
  }
}
.profile-alert {
  margin-bottom: 16px;

  .profile-detail {
    margin-top: 6px;
    font-size: 13px;
    color: $color-text-secondary;
  }

  .profile-chip {
    margin-right: 10px;
    padding: 1px 8px;
    border: 1px solid $color-border;
    border-radius: 10px;
  }

  .profile-tip {
    display: block;
    margin-top: 6px;
  }
}
</style>
