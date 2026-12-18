/**
 * 用户反馈管理 API 封装（SRS M5 反馈视图）
 *
 * 对应后端 /admin/api/v1/feedbacks/* 路由（仅 admin）。
 * 复用全局 api 实例（自动注入 JWT + 解包 {code,message,data}）。
 */
import api from '../api'

// 分页查询反馈列表：支持 status 筛选（pending/processed/resolved）
export const listFeedbacks = (params = {}) => api.get('/feedbacks', { params })

// 更新反馈状态：status ∈ {pending, processed, resolved}
export const updateFeedbackStatus = (id, status) =>
  api.put(`/feedbacks/${id}/status`, { status })

/**
 * 下载反馈附件（T06375 / REQ-026 P1）。
 *
 * 附件接口要求 admin 鉴权，不能用普通 <a href>；走 axios blob + Cookie，
 * 若后端返回 JSON 错误信封（如 404 反馈/附件不存在）则解析后抛错，避免把错误 JSON 存成文件。
 */
export const downloadFeedbackAttachment = async (id, index, filename) => {
  const blob = await api.get(`/feedbacks/${id}/attachments/${index}`, { responseType: 'blob' })
  if (blob.type && blob.type.includes('application/json')) {
    const payload = JSON.parse(await blob.text())
    throw new Error(payload.message || '附件下载失败')
  }
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename || 'attachment'
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}
