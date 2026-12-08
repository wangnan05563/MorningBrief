/**
 * H1/H4：数据库维护页两条高危写路径必须保持「目标/内容快照一致」。
 *
 * H1：删除目标从点击那一刻冻结，预览、标题、确认词、API 调用只认 deleteTarget；
 *     预览后/弹窗打开后切表必须取消，且确认删除有提交锁。
 * H4：导入预览必须带 table/content/format/mode 快照和请求序号；
 *     确认导入只提交快照，输入变化或旧预览晚到都不能重新获得确认资格。
 *
 * 这些是页面内的装配约束，故按源码契约守；真正的行为走查见报告 H1/H4。
 * 运行：cd apps/admin-web && node --test tests/unit/db-admin-race-guards.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

const VIEW = readFileSync(
  new URL('../../src/views/maintenance/DatabaseAdmin.vue', import.meta.url),
  'utf8',
)

function slice(src, startMarker, endMarker) {
  const at = src.indexOf(startMarker)
  assert.notEqual(at, -1, `源码里找不到 ${startMarker}`)
  const rest = src.slice(at)
  const end = endMarker ? rest.indexOf(endMarker) : -1
  return end > 0 ? rest.slice(0, end) : rest
}

describe('H1 删除目标冻结与提交锁', () => {
  const handleDelete = slice(VIEW, 'async function handleDelete(row) {', '\nasync function handleBatchDelete')
  const handleBatch = slice(VIEW, 'async function handleBatchDelete() {', '\nasync function confirmDelete')
  const confirmDelete = slice(VIEW, 'async function confirmDelete() {', '\n// ---- 导出 ----')
  const dialog = slice(VIEW, '<!-- 删除确认弹窗', '<!-- 导入弹窗')

  it('单行删除先冻结 target，预览请求不再读 selectedTable', () => {
    assert.match(handleDelete, /const target = selectedTable\.value/, '必须在 await 前捕获目标表')
    assert.match(handleDelete, /deleteTarget\.value = target/)
    assert.match(handleDelete, /await cascadePreview\(target, deleteIds\.value\)/)
    assert.doesNotMatch(handleDelete, /cascadePreview\(selectedTable\.value/, '预览不能读会变化的 selectedTable')
  })

  it('预览返回后若表已切换，取消本次删除而不是打开确认框', () => {
    assert.match(handleDelete, /if \(selectedTable\.value !== target\)/)
    assert.match(handleDelete, /resetDeleteState\(\)/)
    assert.match(handleDelete, /表已切换，本次删除已取消/)
  })

  it('批量删除同样冻结目标并校验切换', () => {
    assert.match(handleBatch, /const target = selectedTable\.value/)
    assert.match(handleBatch, /deleteTarget\.value = target/)
    assert.match(handleBatch, /await cascadePreview\(target, deleteIds\.value\)/)
    assert.match(handleBatch, /if \(selectedTable\.value !== target\)/)
  })

  it('确认删除只读 deleteTarget，并再次校验当前表', () => {
    assert.match(confirmDelete, /if \(deleting\.value\) return/, '必须有提交锁')
    assert.match(confirmDelete, /const target = deleteTarget\.value/, '确认目标必须来自快照')
    assert.match(confirmDelete, /if \(selectedTable\.value !== target\)/, '弹窗打开后切表必须拒绝')
    assert.match(confirmDelete, /deleteRow\(target, ids\[0\], confirmText\)/)
    assert.match(confirmDelete, /batchDelete\(target, ids, confirmText\)/)
    assert.doesNotMatch(confirmDelete, /deleteRow\(selectedTable\.value/, 'API 调用不能回读 selectedTable')
  })

  it('弹窗标题、确认词、按钮态全部围绕 deleteTarget', () => {
    assert.match(dialog, /删除「\{\{ deleteTargetLabel \}\}」（\{\{ deleteTarget \}\}）/)
    assert.match(dialog, /请输入表名 <code>\{\{ deleteTarget \}\}<\/code>/)
    assert.match(dialog, /:disabled="!canConfirmDelete \|\| deleting"/)
    assert.doesNotMatch(dialog, /selectedTableLabel/, '不能在目标表与当前表之间取先命中的标签')
  })

  it('预览/确认在途时冻结表切换与删除入口', () => {
    assert.match(VIEW, /:disabled="deleteBusy"/)
    assert.match(
      VIEW,
      /const deleteBusy = computed\([\s\S]*?deletePreviewing\.value[\s\S]*?deleting\.value[\s\S]*?deleteDialogVisible\.value/,
      '删除流程的 busy 态必须覆盖预览、提交和弹窗打开阶段',
    )
    assert.match(VIEW, /if \(deleteBusy\.value\)[\s\S]*?暂不能切换数据表/)
  })
})

describe('H4 导入预览快照与提交一致性', () => {
  const preview = slice(VIEW, 'async function handlePreviewImport() {', '\n// M49：重新打开导入弹窗')
  const submit = slice(VIEW, 'async function handleImport() {', '\n// ---- 审计日志 ----')
  const invalidate = slice(VIEW, 'function invalidateImportPreview() {', '\n\nasync function handlePreviewImport')
  const dialog = slice(VIEW, '<!-- 导入弹窗', '<!-- 删除确认弹窗')

  it('预览前生成四元快照，请求只使用快照', () => {
    assert.match(VIEW, /function currentImportSnapshot\(\)/)
    for (const key of ['table', 'content', 'format', 'mode']) {
      assert.match(VIEW, new RegExp(`${key}:`), `快照缺少 ${key}`)
    }
    assert.match(preview, /const snapshot = currentImportSnapshot\(\)/)
    assert.match(preview, /previewImport\(\s*snapshot\.table,\s*snapshot\.content,\s*snapshot\.format,\s*snapshot\.mode/)
  })

  it('在途预览有请求序号，返回后先校验序号与快照', () => {
    assert.match(preview, /const seq = \+\+importPreviewSeq/)
    assert.match(preview, /if \(seq !== importPreviewSeq\) return/)
    assert.match(preview, /if \(!matchesImportSnapshot\(snapshot\)\)/)
    assert.match(preview, /importPreviewSnapshot\.value = snapshot/)
  })

  it('输入/格式/模式变化会清掉旧预览并推进序号', () => {
    assert.match(invalidate, /importPreviewSeq \+= 1/)
    assert.match(invalidate, /importPreview\.value = null/)
    assert.match(invalidate, /importPreviewSnapshot\.value = null/)
    assert.match(dialog, /@input="invalidateImportPreview"/)
    assert.match(dialog, /@tab-change="invalidateImportPreview"/)
    assert.match(dialog, /@change="invalidateImportPreview"/)
  })

  it('确认导入只提交快照，不再读取当前输入框', () => {
    assert.match(submit, /if \(importing\.value\) return/, '必须有提交锁')
    assert.match(submit, /const snapshot = importPreviewSnapshot\.value/)
    assert.match(submit, /if \(!snapshot \|\| !canImportPreview\.value\)/)
    assert.match(submit, /importRows\(\s*snapshot\.table,\s*snapshot\.content,\s*snapshot\.format,\s*snapshot\.mode/)
    assert.doesNotMatch(submit, /importRows\(\s*selectedTable\.value/, '提交不能回读 selectedTable')
    assert.doesNotMatch(submit, /importRows\([\s\S]*?importContent\.value/, '提交不能回读当前输入框')
  })

  it('确认按钮依赖 canImportPreview，导入在途禁用', () => {
    assert.match(dialog, /:disabled="!canImportPreview \|\| importing"/)
    assert.match(VIEW, /const canImportPreview = computed\(/)
    assert.match(VIEW, /matchesImportSnapshot\(importPreviewSnapshot\.value\)/)
    assert.match(dialog, /:disabled="importing"/, '输入区在导入在途必须禁用')
  })
})

describe('分页事件不能把页码当表名', () => {
  const pagination = slice(VIEW, '<el-pagination', '/>')
  const pageChange = slice(VIEW, 'function onPageChange() {', '\nfunction onPageSizeChange')
  const sizeChange = slice(VIEW, 'function onPageSizeChange() {', '\nasync function loadRows')

  it('current-change / size-change 绑定无参包装函数', () => {
    assert.match(pagination, /@current-change="onPageChange"/)
    assert.match(pagination, /@size-change="onPageSizeChange"/)
    assert.doesNotMatch(pagination, /@(current|size)-change="loadRows"/, '事件参数会被当成表名')
  })

  it('翻页保留当前表，改页大小回到第一页', () => {
    assert.match(pageChange, /loadRows\(\)/, '翻页必须按当前表加载')
    assert.doesNotMatch(pageChange, /loadRows\(.*selectedTable/)
    assert.match(sizeChange, /currentPage\.value = 1/)
    assert.match(sizeChange, /loadRows\(\)/)
  })
})

describe('低优先级第 16 条：切表旧续体不再打扰新表', () => {
  const select = slice(VIEW, 'async function selectTable(name) {', '\nasync function loadSchema')
  const schema = slice(VIEW, 'async function loadSchema(tableArg = selectedTable.value) {', '\nasync function loadRows')
  const rows = slice(VIEW, 'async function loadRows(tableArg = selectedTable.value) {', '\n// 错误态里的「重试」')

  it('selectTable 把表名显式传给 schema/rows，并校验当前表', () => {
    assert.match(select, /await loadSchema\(name\)/)
    assert.match(select, /if \(selectedTable\.value !== name\) return/)
    assert.match(select, /await loadRows\(name\)/)
    assert.doesNotMatch(select, /await loadRows\(\)/, '不能无参续体读取全局 selectedTable')
  })

  it('schema/rows 收到的表不是当前表时直接放弃，不发出多余请求', () => {
    assert.match(schema, /const table = tableArg/)
    assert.match(schema, /if \(!table \|\| table !== selectedTable\.value\) return/)
    assert.match(rows, /const table = tableArg/)
    assert.match(rows, /if \(!table \|\| table !== selectedTable\.value\) return/)
    assert.doesNotMatch(rows, /const table = selectedTable\.value/)
  })
})
