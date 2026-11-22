/**
 * 数据库维护 API 封装
 *
 * 对应后端 /admin/api/v1/db-admin/* 路由
 * 所有接口需 admin 角色（axios 拦截器自动注入 Bearer token）
 */
import api from './index'

// 危险操作不再内置确认令牌：前端只提交「确认文本」（表名 / IMPORT），
// 真正的开关是后端 DB_ADMIN_CONFIRM_TOKEN 配置（未配置即禁止危险操作）。

// ---- 表浏览 ----

/** 列出所有白名单表及行数 */
export function listTables() {
  // 页面有 ListLoadError 承载失败语义；silent 避免同一次失败再弹一条全局 toast。
  return api.get('/db-admin/tables', { silent: true })
}

/** 获取表结构（列信息） */
export function getTableSchema(table) {
  return api.get(`/db-admin/tables/${table}/schema`, { silent: true })
}

// ---- 行级查询 ----

/** 分页查询表数据 */
export function listRows(table, params = {}) {
  return api.get(`/db-admin/tables/${table}/rows`, { params, silent: true })
}

// ---- 行 CRUD ----

/** 新增一行 */
export function createRow(table, values) {
  return api.post(`/db-admin/tables/${table}/rows`, { values })
}

/** 更新一行（主键不可更新） */
export function updateRow(table, pkValue, values) {
  return api.patch(`/db-admin/tables/${table}/rows/${pkValue}`, { values })
}

/** 删除一行（含级联，需手输表名作为确认文本） */
export function deleteRow(table, pkValue, confirmText) {
  return api.delete(`/db-admin/tables/${table}/rows/${pkValue}`, {
    params: { confirm_text: confirmText },
  })
}

/** 批量删除（需手输表名作为确认文本） */
export function batchDelete(table, ids, confirmText) {
  return api.post(`/db-admin/tables/${table}/rows/batch-delete`, {
    ids,
    confirm_text: confirmText,
  })
}

// ---- 级联预览 ----

/**
 * 预览级联删除影响范围
 *
 * silent：失败由调用方给出「已禁止删除」的完整语义（与频道/工作流删除预览同口径），
 * 避免拦截器再弹一条、用户看到同一件事两句说明。
 */
export function cascadePreview(table, ids) {
  return api.post(`/db-admin/tables/${table}/cascade-preview`, { ids }, { silent: true })
}

// ---- 导出 ----

/** 导出表数据（返回 Blob，触发下载） */
export async function exportRows(table, format = 'csv') {
  const response = await api.get(`/db-admin/tables/${table}/export`, {
    params: { format },
    responseType: 'blob',
  })
  // 触发浏览器下载
  const url = URL.createObjectURL(response)
  const link = document.createElement('a')
  link.href = url
  link.download = `${table}_export.${format}`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

// ---- 导入 ----

/** 导入前 dry-run 预览：只读，返回预计新增/更新/冲突行数与错误明细 */
export function previewImport(table, content, format = 'csv', mode = 'insert') {
  return api.post(`/db-admin/tables/${table}/import/preview`, {
    content,
    format,
    mode,
  })
}

/** 导入数据（需确认文本 IMPORT）；原始文本交后端用标准 csv/json 解析 */
export function importRows(table, content, format = 'csv', mode = 'insert') {
  return api.post(`/db-admin/tables/${table}/import`, {
    content,
    format,
    mode,
    confirm_text: 'IMPORT',
  })
}

// ---- 审计日志 ----

/** 查询数据库维护审计日志 */
export function listAuditLogs(limit = 100) {
  // 页面弹窗自己给出失败提示；silent 避免同一次失败被拦截器再弹一条
  return api.get('/db-admin/audit-log', { params: { limit }, silent: true })
}
