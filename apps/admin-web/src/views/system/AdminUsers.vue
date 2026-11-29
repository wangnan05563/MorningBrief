<template>
  <div class="page-container admin-users-page" data-guide="admin-users-page">
    <div class="top-bar">
      <el-input
        v-model="keyword"
        class="search-input"
        placeholder="搜索用户名 / 昵称"
        aria-label="搜索用户名或昵称"
        clearable
        @keyup.enter="search"
        @clear="search"
      />
      <el-button :loading="loading" @click="search">查询</el-button>
      <el-button type="primary" :icon="Plus" @click="openCreate">新增账号</el-button>
    </div>

    <el-alert type="info" :closable="false" show-icon class="scope-tip">
      <template #title>
        这里管理的是可登录运营后台的账号（管理员 / 运营）。小程序终端用户请在移动端「用户管理」中处理。
      </template>
    </el-alert>

    <div class="list-head">
      <h2 id="admin-users-list-title" class="list-head__title">后台账号列表</h2>
      <span class="list-head__count">共 {{ total }} 个账号</span>
    </div>

    <section class="list-section" role="region" aria-labelledby="admin-users-list-title">
      <el-card shadow="never">
        <ListLoadError
          v-if="error"
          :message="error"
          :retrying="loading"
          :stale="stale"
          subject="账号列表"
          @retry="load"
        />
      <el-table
        v-if="!error || list.length > 0"
        ref="tableRef"
        data-guide="admin-users-table"
        :data="list"
        v-loading="loading"
        stripe
      >
        <el-table-column label="用户名" min-width="140">
          <template #default="{ row }">
            <span>{{ row.username }}</span>
            <el-tag v-if="isSelf(row)" size="small" type="info" effect="plain" class="self-tag">
              当前登录
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="nickname" label="昵称" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ row.nickname || '-' }}</template>
        </el-table-column>
        <el-table-column label="角色" width="100">
          <template #default="{ row }">
            <el-tag :type="enumTagType(ADMIN_ROLE, row.role)" effect="plain">
              {{ enumLabel(ADMIN_ROLE, row.role) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status ? 'success' : 'info'" effect="plain">
              {{ row.status ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近登录" width="170">
          <template #default="{ row }">{{ formatTime(row.last_login_at) }}</template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatTime(row.created_at) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-button
              link
              type="primary"
              class="row-action"
              :disabled="stale"
              :aria-label="`编辑账号 ${row.username}`"
              @click="openEdit(row)"
            >
              编辑
            </el-button>
            <el-button
              link
              type="primary"
              class="row-action"
              :disabled="stale || isSelf(row)"
              :aria-label="`重置口令：${row.username}`"
              @click="openReset(row)"
            >
              重置口令
            </el-button>
            <el-button
              link
              class="row-action"
              :type="row.status ? 'warning' : 'success'"
              :disabled="stale || isSelf(row)"
              :aria-label="`${row.status ? '禁用' : '启用'}账号 ${row.username}`"
              @click="toggleStatus(row)"
            >
              {{ row.status ? '禁用' : '启用' }}
            </el-button>
            <el-button
              link
              type="danger"
              class="row-action"
              :disabled="stale || isSelf(row)"
              :aria-label="`删除账号 ${row.username}`"
              @click="remove(row)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div v-if="!loading" class="empty-state" data-guide="admin-users-empty">
            <p class="empty-state__title">
              {{ keyword ? '没有找到匹配的账号' : '还没有后台账号' }}
            </p>
            <p class="empty-state__hint">
              {{
                keyword
                  ? '试试其他用户名或昵称，或清空搜索查看全部账号。'
                  : '创建第一个后台账号后，就能在这里管理登录权限。'
              }}
            </p>
            <el-button v-if="keyword" @click="clearSearch">清空搜索</el-button>
            <el-button v-else type="primary" :icon="Plus" @click="openCreate">新增账号</el-button>
          </div>
        </template>
      </el-table>
      <p class="table-scroll-hint">表格较宽，左右滑动可查看完整字段。</p>
      <div v-if="total > pageSize" class="pager">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          background
          layout="total, sizes, prev, pager, next"
          :page-sizes="[20, 50, 100]"
          :total="total"
          @current-change="load"
          @size-change="onPageSizeChange"
        />
      </div>
      </el-card>
    </section>

    <!-- T02909：账号增删改停都写 category=admin_user，审计挂在动作发生的同页 -->
    <AuditTrail
      ref="auditRef"
      category="admin_user"
      guide="admin-user-audit"
      title="最近账号变更审计"
      :limit="5"
    />

    <el-dialog
      v-model="createVisible"
      title="新增后台账号"
      width="480px"
      :close-on-click-modal="false"
      @closed="resetCreateForm"
    >
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-position="top">
        <el-form-item label="用户名" prop="username">
          <el-input v-model="createForm.username" placeholder="3-32 位字母、数字或下划线" autocomplete="off" />
        </el-form-item>
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="createForm.nickname" placeholder="用于列表与审计展示（可选）" />
        </el-form-item>
        <el-form-item label="角色" prop="role">
          <el-select v-model="createForm.role" class="full-width">
            <el-option
              v-for="opt in roleOptions"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="初始口令" prop="password">
          <el-input
            v-model="createForm.password"
            type="password"
            show-password
            autocomplete="new-password"
            :maxlength="MAX_ADMIN_PASSWORD_LEN"
            :placeholder="`${MIN_ADMIN_PASSWORD_LEN}-${MAX_ADMIN_PASSWORD_LEN} 个字符（≤${MAX_ADMIN_PASSWORD_BYTES} 字节）`"
          />
        </el-form-item>
        <el-form-item label="备注 / 原因（可选，会写入审计）" prop="reason">
          <el-input v-model="createForm.reason" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCreate">创建</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="editVisible"
      :title="`编辑账号「${editForm.username}」`"
      width="480px"
      :close-on-click-modal="false"
      @closed="resetEditForm"
    >
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-position="top">
        <el-form-item label="昵称" prop="nickname">
          <el-input v-model="editForm.nickname" placeholder="留空表示不设置昵称" />
        </el-form-item>
        <el-form-item label="角色" prop="role">
          <el-select v-model="editForm.role" class="full-width" :disabled="editingSelf">
            <el-option
              v-for="opt in roleOptions"
              :key="opt.value"
              :label="opt.label"
              :value="opt.value"
            />
          </el-select>
          <div v-if="editingSelf" class="field-hint">不能修改自己的角色</div>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-switch
            v-model="editForm.status"
            :active-value="1"
            :inactive-value="0"
            active-text="启用"
            inactive-text="禁用"
            :disabled="editingSelf"
          />
          <div v-if="editingSelf" class="field-hint">不能禁用当前登录的账号</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitEdit">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="resetVisible"
      :title="`重置口令「${resetForm.username}」`"
      width="480px"
      :close-on-click-modal="false"
      @closed="resetResetForm"
    >
      <el-alert type="warning" :closable="false" show-icon class="reset-tip">
        <template #title>
          重置后该账号的旧口令立即失效；已登录的会话最长仍会持续到当前凭证过期（约 2 小时）。
          如需立即失效，请让其先退出登录。
        </template>
      </el-alert>
      <el-form ref="resetFormRef" :model="resetForm" :rules="resetRules" label-position="top">
        <el-form-item label="新口令" prop="password">
          <el-input
            v-model="resetForm.password"
            type="password"
            show-password
            autocomplete="new-password"
            :maxlength="MAX_ADMIN_PASSWORD_LEN"
            :placeholder="`${MIN_ADMIN_PASSWORD_LEN}-${MAX_ADMIN_PASSWORD_LEN} 个字符（≤${MAX_ADMIN_PASSWORD_BYTES} 字节）`"
          />
        </el-form-item>
        <el-form-item label="确认新口令" prop="confirm">
          <el-input
            v-model="resetForm.confirm"
            type="password"
            show-password
            autocomplete="new-password"
            :maxlength="MAX_ADMIN_PASSWORD_LEN"
            placeholder="请再次输入新口令"
          />
        </el-form-item>
        <el-form-item label="操作原因（可选，会写入审计）" prop="reason">
          <el-input v-model="resetForm.reason" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="warning" :loading="submitting" @click="submitReset">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
/**
 * 后台账号管理（T03439，参考 wiki 项目用户权限模块）
 *
 * 管的是「能登录后台的账号」，与移动端 C 端用户管理（/m/manage/users）不是一件事。
 * 与后端同口径的守卫在这里也做一遍：自己不能降级/禁用/删自己，最后一个启用管理员不能动。
 * 服务端仍是最终判据——前端守卫只负责把不可点的按钮先灰掉。
 *
 * 会话边界：admin JWT 有效期 2 小时，禁用/降级不会立刻吊销已签发 token，
 * 因此界面文案只承诺「下次登录被拒」，不承诺「立即下线」。
 */
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { Plus } from '@element-plus/icons-vue'
import { ElMessage } from '../../utils/message'
import { errorText } from '../../utils/errorText'
import { dangerConfirmWithReason } from '../../utils/dangerConfirm'
import { useUserStore } from '../../stores/user'
import { ADMIN_ROLE, enumLabel, enumOptions, enumTagType } from '../../constants/enums'
import {
  MIN_ADMIN_PASSWORD_LEN,
  MAX_ADMIN_PASSWORD_LEN,
  MAX_ADMIN_PASSWORD_BYTES,
  exceedsPasswordByteLimit,
  passwordByteLimitMessage,
} from '../../constants/password'
import {
  createAdminUser,
  deleteAdminUser,
  listAdminUsers,
  updateAdminUser,
} from '../../api/adminUsers'
import ListLoadError from '../../components/ListLoadError.vue'
import AuditTrail from '../../components/AuditTrail.vue'

const userStore = useUserStore()
const roleOptions = enumOptions(ADMIN_ROLE)

const keyword = ref('')
const list = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(20)
const loading = ref(false)
const error = ref('')
const submitting = ref(false)
const tableRef = ref()
const auditRef = ref()
// 刷新失败但已有旧数据：错误条说「下方是上次数据」，表格就绝不能同时被藏起来
const stale = computed(() => Boolean(error.value) && list.value.length > 0)

// 请求序号：快速改关键词/翻页时，旧响应不能覆盖新响应
let loadSeq = 0

const createVisible = ref(false)
const createFormRef = ref()
const createForm = reactive({
  username: '',
  nickname: '',
  role: 'operator',
  password: '',
  reason: '',
})

const editVisible = ref(false)
const editFormRef = ref()
const editForm = reactive({
  id: null,
  username: '',
  nickname: '',
  role: 'operator',
  status: 1,
  originRole: 'operator',
  originStatus: 1,
  originNickname: '',
})

const resetVisible = ref(false)
const resetFormRef = ref()
const resetForm = reactive({
  id: null,
  username: '',
  password: '',
  confirm: '',
  reason: '',
})

const editingSelf = computed(() => editForm.username === userStore.username)

const createRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    {
      pattern: /^[A-Za-z0-9_]{3,32}$/,
      message: '用户名需为 3-32 位字母、数字或下划线',
      trigger: 'blur',
    },
  ],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  password: [
    { required: true, message: '请输入初始口令', trigger: 'blur' },
    {
      min: MIN_ADMIN_PASSWORD_LEN,
      message: `口令至少 ${MIN_ADMIN_PASSWORD_LEN} 位`,
      trigger: 'blur',
    },
    {
      max: MAX_ADMIN_PASSWORD_LEN,
      message: `口令最多 ${MAX_ADMIN_PASSWORD_LEN} 个字符`,
      trigger: 'blur',
    },
    {
      validator: (_rule, value, callback) =>
        exceedsPasswordByteLimit(value)
          ? callback(new Error(passwordByteLimitMessage('口令')))
          : callback(),
      trigger: 'blur',
    },
  ],
}

const editRules = {
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
}

const resetRules = {
  password: [
    { required: true, message: '请输入新口令', trigger: 'blur' },
    {
      min: MIN_ADMIN_PASSWORD_LEN,
      message: `口令至少 ${MIN_ADMIN_PASSWORD_LEN} 位`,
      trigger: 'blur',
    },
    {
      max: MAX_ADMIN_PASSWORD_LEN,
      message: `口令最多 ${MAX_ADMIN_PASSWORD_LEN} 个字符`,
      trigger: 'blur',
    },
    {
      validator: (_rule, value, callback) =>
        exceedsPasswordByteLimit(value)
          ? callback(new Error(passwordByteLimitMessage('口令')))
          : callback(),
      trigger: 'blur',
    },
  ],
  confirm: [
    { required: true, message: '请再次输入新口令', trigger: 'blur' },
    {
      validator: (_rule, value, callback) => {
        if (value !== resetForm.password) callback(new Error('两次输入的口令不一致'))
        else callback()
      },
      trigger: 'blur',
    },
  ],
}

function isSelf(row) {
  return row.username === userStore.username
}

function formatTime(iso) {
  if (!iso) return '-'
  return iso.replace('T', ' ').slice(0, 19)
}

function syncTableLabel() {
  // el-table 的 aria 属性落在外层 div，原生 table 仍无名；给读屏补一个表格名。
  nextTick(() => {
    const root = tableRef.value?.$el
    root?.querySelectorAll('table').forEach((nativeTable) => {
      nativeTable.setAttribute('aria-label', '后台账号列表')
    })
  })
}

async function load() {
  const seq = ++loadSeq
  loading.value = true
  error.value = ''
  try {
    const data = await listAdminUsers({
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: pageSize.value,
    })
    if (seq !== loadSeq) return
    const rows = data?.list ?? []
    list.value = rows
    const nextTotal = Number(data?.total ?? rows.length)
    total.value = Number.isFinite(nextTotal) ? nextTotal : rows.length
    syncTableLabel()
    // 删掉当前页最后一条（或筛选后页码越界）时回退到最后一个有效页
    const maxPage = Math.max(1, Math.ceil(total.value / pageSize.value))
    if (rows.length === 0 && page.value > maxPage) {
      page.value = maxPage
      return load()
    }
  } catch (e) {
    if (seq !== loadSeq) return
    error.value = errorText(e, '账号列表读取失败')
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function search() {
  page.value = 1
  load()
}

// 账号动作写审计；同页审计块必须跟着刷新，否则用户看到的是操作前的旧记录
async function refreshAll() {
  await Promise.all([load(), auditRef.value?.reload()])
}

function clearSearch() {
  keyword.value = ''
  search()
}

function onPageSizeChange() {
  page.value = 1
  load()
}

function openCreate() {
  createVisible.value = true
}

function resetCreateForm() {
  createFormRef.value?.resetFields()
  Object.assign(createForm, {
    username: '',
    nickname: '',
    role: 'operator',
    password: '',
    reason: '',
  })
}

async function submitCreate() {
  try {
    await createFormRef.value.validate()
  } catch {
    return
  }
  submitting.value = true
  try {
    await createAdminUser({
      username: createForm.username.trim(),
      nickname: createForm.nickname.trim(),
      role: createForm.role,
      password: createForm.password,
      reason: createForm.reason.trim(),
    })
    createVisible.value = false
    ElMessage.success('账号已创建')
    await refreshAll()
  } catch {
    // 拦截器已提示（重名 / 口令长度 / 角色非法等）
  } finally {
    submitting.value = false
  }
}

function openEdit(row) {
  Object.assign(editForm, {
    id: row.id,
    username: row.username,
    nickname: row.nickname || '',
    role: row.role,
    status: row.status,
    originRole: row.role,
    originStatus: row.status,
    originNickname: row.nickname || '',
  })
  editVisible.value = true
}

function resetEditForm() {
  editFormRef.value?.resetFields()
}

async function submitEdit() {
  try {
    await editFormRef.value.validate()
  } catch {
    return
  }

  const payload = {}
  const lines = []
  if (editForm.role !== editForm.originRole) {
    payload.role = editForm.role
    lines.push(
      `角色：${enumLabel(ADMIN_ROLE, editForm.originRole)} → ${enumLabel(ADMIN_ROLE, editForm.role)}`,
    )
  }
  if (editForm.status !== editForm.originStatus) {
    payload.status = editForm.status
    lines.push(`状态：${editForm.originStatus ? '启用' : '禁用'} → ${editForm.status ? '启用' : '禁用'}`)
  }
  if (editForm.nickname.trim() !== editForm.originNickname) {
    payload.nickname = editForm.nickname.trim()
  }

  if (!Object.keys(payload).length) {
    ElMessage.info('没有修改')
    return
  }

  if (lines.length) {
    const nextStatus = payload.status ?? editForm.originStatus
    if (nextStatus === 0) {
      lines.push('禁用后该账号无法再登录；已登录的会话最长再持续约 2 小时。')
    }
    if (payload.role === 'operator' && editForm.originRole === 'admin') {
      lines.push('降级后该账号不能再执行管理员操作；已签发的会话最长再持续约 2 小时。')
    }
    const { confirmed, reason } = await dangerConfirmWithReason({
      action: '修改后台账号',
      target: `「${editForm.username}」`,
      scope: '后台账号 1 个',
      lines,
      irreversible: '权限调整可再改回，但调整期间的操作权限不会追溯。',
      confirmLabel: '确认修改',
    })
    if (!confirmed) return
    payload.reason = reason
  }

  submitting.value = true
  try {
    await updateAdminUser(editForm.id, payload)
    editVisible.value = false
    ElMessage.success('账号已更新')
    await refreshAll()
  } catch {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

function openReset(row) {
  if (isSelf(row)) {
    ElMessage.info('请在右上角「修改密码」中修改自己的登录口令')
    return
  }
  Object.assign(resetForm, {
    id: row.id,
    username: row.username,
    password: '',
    confirm: '',
    reason: '',
  })
  resetVisible.value = true
}

function resetResetForm() {
  resetFormRef.value?.resetFields()
}

async function submitReset() {
  try {
    await resetFormRef.value.validate()
  } catch {
    return
  }
  submitting.value = true
  try {
    await updateAdminUser(resetForm.id, {
      password: resetForm.password,
      reason: resetForm.reason.trim(),
    })
    resetVisible.value = false
    ElMessage.success('口令已重置，请通过安全渠道告知对方')
    await refreshAll()
  } catch {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}

async function toggleStatus(row) {
  if (isSelf(row)) {
    ElMessage.info('不能禁用当前登录的账号')
    return
  }
  const next = row.status ? 0 : 1
  const action = next ? '启用后台账号' : '禁用后台账号'
  const { confirmed, reason } = await dangerConfirmWithReason({
    action,
    target: `「${row.username}」`,
    scope: '后台账号 1 个',
    lines: next
      ? ['启用后该账号可重新登录后台。']
      : [
          '禁用后该账号无法再登录后台。',
          '已登录的会话最长再持续约 2 小时；如需立即失效，请让其先退出登录。',
        ],
    irreversible: next ? '可随时改回禁用。' : '可随时改回启用，但禁用期间的访问不会被补回。',
    confirmLabel: `确认${next ? '启用' : '禁用'}`,
  })
  if (!confirmed) return
  try {
    await updateAdminUser(row.id, { status: next, reason })
    ElMessage.success(`已${next ? '启用' : '禁用'}`)
    await refreshAll()
  } catch {
    // 拦截器已提示
  }
}

async function remove(row) {
  if (isSelf(row)) {
    ElMessage.info('不能删除当前登录的账号')
    return
  }
  const { confirmed, reason } = await dangerConfirmWithReason({
    action: '删除后台账号',
    target: `「${row.username}」`,
    scope: '后台账号 1 个',
    lines: ['该账号将立即从列表移除，之后无法登录后台。', '历史审计记录保留。'],
    irreversible: '删除后不可恢复；重新创建同名账号也不会带回旧口令与登录记录。',
    confirmLabel: '确认删除',
  })
  if (!confirmed) return
  try {
    await deleteAdminUser(row.id, reason)
    ElMessage.success('账号已删除')
    await refreshAll()
  } catch {
    // 拦截器已提示
  }
}

onMounted(load)
</script>

<style scoped lang="scss">
.top-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.search-input {
  width: 260px;
}

.scope-tip {
  margin-bottom: 12px;
}

.list-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 8px;

  &__title {
    margin: 0;
    font-size: 14px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__count {
    font-size: 12px;
    color: var(--m-text-sub);
    font-variant-numeric: tabular-nums;
  }
}

.list-section {
  margin-bottom: 16px;
}

/* 行内操作是独立按钮，不是正文链接：补足 24px 最小点击高度 */
.admin-users-page :deep(.el-table .el-button.row-action) {
  min-height: 24px;
  padding-top: 2px;
  padding-bottom: 2px;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
}

.table-scroll-hint {
  display: none;
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--m-text-sub);
}

@media (max-width: 1100px) {
  .table-scroll-hint {
    display: block;
  }
}

.empty-state {
  padding: 18px 0 20px;
  text-align: center;

  &__title {
    margin: 0 0 6px;
    font-size: 14px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__hint {
    margin: 0 0 12px;
    font-size: 13px;
    color: var(--m-text-sub);
  }
}

.self-tag {
  margin-left: 6px;
}

.full-width {
  width: 100%;
}

.field-hint {
  margin-top: 4px;
  font-size: 12px;
  color: var(--m-text-sub);
}

.reset-tip {
  margin-bottom: 12px;
}
</style>
