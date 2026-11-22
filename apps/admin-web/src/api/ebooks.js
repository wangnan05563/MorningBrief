/**
 * 找书工具 API 封装（T00601 / T00603）
 *
 * 对应后端 /admin/api/v1/ebooks/*（已在 main.py 挂载 b_ebooks_router），需管理员权限。
 *
 * 定位：自动化「找书」——在书源仓库的 1000 个分类清单里检索书名/作者并给出下载链接；
 * 「取件」由人工完成（链接为城通网盘，无直链），下载 EPUB/DOCX 后到「素材录入」上传入库。
 */
import api from '../api'

// 书源全部分类（用于下拉筛选）
export const getEbookCategories = (force = false) =>
  api.get('/ebooks/categories', { params: { force } })

// 按关键词检索书名/作者；category 为空则走全量索引（索引未就绪时返回 428 并触发构建）
// 分类快路径首次加载书源文件可能超过默认 15s，这里给 30s；silent 由页面统一渲染持续性错误态，
// 避免同一次失败既弹顶部 toast、又在结果区显示 banner（且 toast 会带出 timeout of 15000ms 原文）。
export const searchEbooks = ({ keyword, category = '', limit = 20 }) =>
  api.get('/ebooks/search', {
    params: { keyword, ...(category ? { category } : {}), limit },
    timeout: 30000,
    silent: true,
  })

// T00810：从书源索引无重复随机抽取书名（供「随机」按钮浏览；不足 limit 返回全部）
export const getRandomEbooks = (limit = 10) =>
  api.get('/ebooks/random', { params: { limit }, silent: true })

// 书源索引状态（就绪 / 构建进度）
export const getEbookIndexStatus = () => api.get('/ebooks/index/status')

// 重建书源索引（后台执行，约 2-5 分钟；进度走 status 轮询）
export const rebuildEbookIndex = () => api.post('/ebooks/index/rebuild')

// T00626：加入待讲书单（为检索命中的书写入一条"待上传书稿"的素材占位，幂等）
export const createDraftMaterial = (payload) => api.post('/ebooks/draft-material', payload)
