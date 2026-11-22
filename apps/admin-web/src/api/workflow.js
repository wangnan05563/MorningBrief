/**
 * 工作流 API 封装
 *
 * 对应后端 /admin/api/v1/workflows/* 路由
 * 复用全局 axios 实例（已注入 JWT + 解包响应）
 */
import api from '../api'

/**
 * 工作流详情（含步骤时间线、每步错误与重试次数）
 *
 * 队列页的「任务详情」抽屉与工作流详情页共用同一份后端详情，
 * 不能只拿列表行里的基础字段渲染——列表接口不下发 steps/error 明细，
 * 否则抽屉会永远显示「暂无步骤数据」，失败任务也看不到原因。
 *
 * @param {string} workflowId 工作流 ID
 * @param {object} [config] axios 配置；调用方可传 `{ silent: true }` 自行渲染错误态
 */
export const getWorkflowDetail = (workflowId, config) =>
  api.get(`/workflows/${encodeURIComponent(workflowId)}`, config)

/**
 * 手动触发单个频道工作流
 * @param {number|null} channelId 频道 ID，为空时使用默认提示词
 * @param {object} [options]
 * @param {boolean} [options.skipCrawl=false] 跳过爬虫：文档/手动选题场景素材已入库，
 *        工作流从 rewrite 开始（跳过 crawl 步骤）。课程/资料类频道手动触发须开启。
 * @param {string} [options.episodeDate] 节目日期 YYYY-MM-DD，默认今天
 * @param {boolean} [options.silent=false] 失败提示由调用方承担（如批量重试的对话框已列出每个频道的原因）
 */
export const triggerWorkflow = (channelId, options = {}) => {
  const payload = {}
  if (channelId) payload.channel_id = channelId
  if (options.skipCrawl) payload.skip_crawl = true
  if (options.episodeDate) payload.episode_date = options.episodeDate
  return api.post('/workflows/trigger', payload, { silent: options.silent })
}

/**
 * 全频道触发工作流
 *
 * 后端并发触发所有活跃频道，跳过当日已有运行中工作流的频道。
 * trigger_workflow 仅入队不执行实际工作流，通常 1-3s 内返回。
 * timeout 设为 60s 作为安全余量，覆盖频道数量较多时的并发开销。
 *
 * @returns {Promise<{total: number, triggered: Array, skipped: Array, failed: Array}>}
 */
export const triggerAllWorkflows = () =>
  api.post('/workflows/trigger-all', {}, { timeout: 60000 })

/**
 * 批量删除工作流的影响面预览（T02596 / FR-UX-202，只读）
 *
 * 确认框必须展示服务端真实连带条数（稿件/审核/节目/播放记录/保留素材），
 * 而不是把前端选中的 `ids.length` 当成影响面——后者只说「删几条工作流」，
 * 会让人低估被级联删掉的数据量。预览失败时调用方须禁止进入确认（见 C10 口径）。
 *
 * @param {string[]} workflowIds 待删除工作流 ID 列表（1-100，与 batch-delete 同约束）
 * @param {object} [config] axios 配置；页面传 `{ silent: true }` 自行给出失败语义
 */
export const batchDeletePreview = (workflowIds, config) =>
  api.post('/workflows/batch-delete/preview', { workflow_ids: workflowIds }, config)
