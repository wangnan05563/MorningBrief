/**
 * 路由配置 + RBAC 守卫
 *
 * 路由结构：
 * - /login          公开页面（无需登录）
 * - /               主布局（需登录），子路由按职能分组
 *
 * 菜单分组（meta.group，与 Layout.vue 的 groupConfig 一一对应）：
 *   内容运营  - 内容审核、频道管理、素材库管理、讲书稿素材池、素材录入、找书工具、队列管理
 *   广告管理  - 广告素材、投放规则、排期日历
 *   数据分析  - 数据统计、频道健康度、RSS 源状态、LLM 重试指标
 *   AI 自动化 - 工作流监控（仅 admin）、AI 服务（仅 admin）、智能助手（仅 admin）
 *   云端存储  - 云端配置（仅 admin）、文件管理（仅 admin）
 *   系统配置  - 内网穿透（仅 admin）、通知管理（仅 admin）、自动审批（仅 admin）、用户管理（仅 admin）
 *   维护工具  - 参数计算器（仅 admin）、数据库维护（仅 admin）、系统清理（仅 admin）
 *   帮助      - 帮助文档、关于
 *
 * 分组与侧栏由 meta 派生，不手写菜单项；这份注释是给人看的概览，
 * 漂移由 `npm run validate:nav` 校验（见 scripts/validate-nav.mjs）。
 */
import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from '../utils/message'
import { APP_BASE } from '../utils/appPath'
import { crossEndTarget, isMobilePath } from '../utils/urlState'
import { resolveMode, setForcedMode } from '../composables/useIsMobile'
import {
  buildCrossEndNotice,
  clearCrossEndNotice,
  readCrossEndNotice,
  saveCrossEndNotice,
  shouldClearCrossEndNotice,
} from '../utils/crossEndNotice'

const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/login/Login.vue'),
    meta: { public: true },
  },
  {
    path: '/',
    component: () => import('../layouts/Layout.vue'),
    redirect: '/review',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'review',
        name: 'Review',
        component: () => import('../views/review/ReviewList.vue'),
        meta: { title: '内容审核', icon: 'Document', group: '内容运营' },
      },
      {
        path: 'review/:id',
        name: 'ReviewDetail',
        component: () => import('../views/review/ReviewDetail.vue'),
        meta: { title: '审核详情', hidden: true },
      },
      {
        path: 'ads/materials',
        name: 'AdMaterials',
        component: () => import('../views/ad/AdMaterials.vue'),
        meta: { title: '广告素材', icon: 'PictureFilled', group: '广告管理' },
      },
      {
        path: 'ads/placements',
        name: 'AdPlacements',
        component: () => import('../views/ad/AdPlacements.vue'),
        meta: { title: '投放规则', icon: 'Setting', group: '广告管理' },
      },
      {
        path: 'ads/schedule',
        name: 'AdSchedule',
        component: () => import('../views/ad/AdSchedule.vue'),
        meta: { title: '排期日历', icon: 'Calendar', group: '广告管理' },
      },
      {
        path: 'stats',
        name: 'Stats',
        component: () => import('../views/stats/StatsOverview.vue'),
        meta: { title: '数据统计', icon: 'DataLine', group: '数据分析' },
      },
      {
        path: 'stats/channel-health',
        name: 'ChannelHealth',
        component: () => import('../views/stats/ChannelHealth.vue'),
        meta: { title: '频道健康度', icon: 'Histogram', group: '数据分析' },
      },
      {
        path: 'stats/rss-health',
        name: 'RssHealth',
        component: () => import('../views/stats/RssHealth.vue'),
        meta: { title: 'RSS 源状态', icon: 'Connection', group: '数据分析' },
      },
      {
        path: 'stats/llm-metrics',
        name: 'LlmMetrics',
        component: () => import('../views/stats/LlmMetrics.vue'),
        meta: { title: 'LLM 重试指标', icon: 'MagicStick', group: '数据分析' },
      },
      {
        path: 'channels',
        name: 'Channels',
        component: () => import('../views/channel/ChannelManagement.vue'),
        meta: { title: '频道管理', icon: 'Menu', group: '内容运营' },
      },
      {
        // T00716：素材库管理（增删改查 + 筛选分页；讲书稿素材池「从素材库加入」的入口）
        path: 'channels/material-library',
        name: 'MaterialLibrary',
        component: () => import('../views/channel/MaterialLibrary.vue'),
        meta: { title: '素材库管理', icon: 'Notebook', group: '内容运营' },
      },
      {
        // T00656：讲书稿模式与素材池（按频道配置开关/书单/排序/进度）
        path: 'channels/book-pool',
        name: 'BookPool',
        component: () => import('../views/channel/BookPool.vue'),
        meta: { title: '讲书稿素材池', icon: 'Collection', group: '内容运营', requireRole: 'admin' },
      },
      {
        path: 'materials',
        name: 'Materials',
        component: () => import('../views/channel/CourseMaterials.vue'),
        meta: { title: '素材录入', icon: 'Files', group: '内容运营', requireRole: 'admin' },
      },
      {
        path: 'ebooks',
        name: 'BookFinder',
        component: () => import('../views/ebooks/BookFinder.vue'),
        meta: { title: '找书工具', icon: 'Search', group: '内容运营', requireRole: 'admin' },
      },
      {
        path: 'queue',
        name: 'Queue',
        component: () => import('../views/queue/QueueManagement.vue'),
        meta: { title: '队列管理', icon: 'Operation', group: '内容运营' },
      },
      {
        path: 'workflows',
        name: 'Workflows',
        component: () => import('../views/workflow/WorkflowList.vue'),
        meta: { title: '工作流监控', icon: 'Monitor', group: 'AI 自动化', requireRole: 'admin' },
      },
      {
        path: 'workflows/:id',
        name: 'WorkflowDetail',
        component: () => import('../views/workflow/WorkflowDetail.vue'),
        meta: { title: '工作流详情', hidden: true, requireRole: 'admin' },
      },
      {
        path: 'tunnel',
        name: 'Tunnel',
        component: () => import('../views/tunnel/Tunnel.vue'),
        meta: { title: '内网穿透', icon: 'Connection', group: '系统配置', requireRole: 'admin' },
      },
      {
        path: 'ai-config',
        name: 'AIConfig',
        component: () => import('../views/ai/AIConfig.vue'),
        meta: { title: 'AI 服务', icon: 'Cpu', group: 'AI 自动化', requireRole: 'admin' },
      },
      {
        path: 'ai-qa',
        name: 'AIQA',
        component: () => import('../views/ai/KnowledgeQA.vue'),
        meta: { title: '智能助手', icon: 'MagicStick', group: 'AI 自动化', requireRole: 'admin' },
      },
      {
        path: 'cos-config',
        name: 'CosConfig',
        component: () => import('../views/cos/CosConfig.vue'),
        meta: { title: '云端配置', icon: 'Cloudy', group: '云端存储', requireRole: 'admin' },
      },
      {
        path: 'cos-files',
        name: 'CosFiles',
        component: () => import('../views/cos/CosFiles.vue'),
        meta: { title: '文件管理', icon: 'Files', group: '云端存储', requireRole: 'admin' },
      },
      {
        path: 'notification',
        name: 'NotificationConfig',
        component: () => import('../views/notification/NotificationConfig.vue'),
        meta: { title: '通知管理', icon: 'Bell', group: '系统配置', requireRole: 'admin' },
      },
      {
        path: 'auto-review',
        name: 'AutoReviewConfig',
        component: () => import('../views/system/AutoReviewConfig.vue'),
        meta: { title: '自动审批', icon: 'CircleCheck', group: '系统配置', requireRole: 'admin' },
      },
      {
        // T03439：可登录后台的账号（管理员/运营）管理，与移动端终端用户管理分开
        path: 'system/users',
        name: 'AdminUsers',
        component: () => import('../views/system/AdminUsers.vue'),
        meta: { title: '用户管理', icon: 'UserFilled', group: '系统配置', requireRole: 'admin' },
      },
      {
        path: 'tools/calculator',
        name: 'ParamCalculator',
        component: () => import('../views/tools/ParamCalculator.vue'),
        meta: { title: '参数计算器', icon: 'Stopwatch', group: '维护工具', requireRole: 'admin' },
      },
      {
        path: 'db-admin',
        name: 'DatabaseAdmin',
        component: () => import('../views/maintenance/DatabaseAdmin.vue'),
        meta: { title: '数据库维护', icon: 'Coin', group: '维护工具', requireRole: 'admin' },
      },
      {
        path: 'maintenance',
        name: 'Maintenance',
        component: () => import('../views/maintenance/Maintenance.vue'),
        meta: { title: '系统清理', icon: 'Brush', group: '维护工具', requireRole: 'admin' },
      },
      {
        path: 'help',
        name: 'Help',
        component: () => import('../views/help/Help.vue'),
        meta: { title: '帮助文档', icon: 'QuestionFilled', group: '帮助' },
      },
      {
        path: 'about',
        name: 'About',
        component: () => import('../views/about/About.vue'),
        meta: { title: '关于', icon: 'InfoFilled', group: '帮助', requireRole: 'admin' },
      },
    ],
  },
  // ===== 移动端适配模式（/m 命名空间）=====
  // 与 PC 端共用鉴权、API 服务层与 Pinia stores；各视图懒加载，独立分包，不影响 PC 包体。
  {
    path: '/m/login',
    name: 'MobileLogin',
    component: () => import('../views/mobile/Login.vue'),
    meta: { public: true },
  },
  {
    path: '/m',
    component: () => import('../layouts/MobileLayout.vue'),
    redirect: '/m/home',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'home',
        name: 'MobileHome',
        component: () => import('../views/mobile/Home.vue'),
        meta: { title: '首页' },
      },
      {
        path: 'review',
        name: 'MobileReview',
        component: () => import('../views/mobile/ReviewList.vue'),
        meta: { title: '审批' },
      },
      {
        path: 'message',
        name: 'MobileMessage',
        component: () => import('../views/mobile/Message.vue'),
        meta: { title: '消息' },
      },
      {
        path: 'mine',
        name: 'MobileMine',
        component: () => import('../views/mobile/Mine.vue'),
        meta: { title: '我的' },
      },
      // ===== 移动端管理（仅管理员，/m 命名空间下共用 MobileLayout 标签栏） =====
      {
        path: 'manage',
        name: 'MobileManage',
        component: () => import('../views/mobile/ManageHome.vue'),
        meta: { title: '管理', requireRole: 'admin' },
      },
      {
        path: 'manage/users',
        name: 'MobileManageUsers',
        component: () => import('../views/mobile/ManageUsers.vue'),
        meta: { title: '用户管理', requireRole: 'admin', hidden: true },
      },
      {
        path: 'manage/feedback',
        name: 'MobileManageFeedback',
        component: () => import('../views/mobile/ManageFeedback.vue'),
        meta: { title: '用户反馈', requireRole: 'admin', hidden: true },
      },
      {
        path: 'manage/channels',
        name: 'MobileManageChannels',
        component: () => import('../views/mobile/ManageChannels.vue'),
        meta: { title: '频道管理', requireRole: 'admin', hidden: true },
      },
      {
        path: 'manage/ads',
        name: 'MobileManageAds',
        component: () => import('../views/mobile/ManageAds.vue'),
        meta: { title: '广告投放', requireRole: 'admin', hidden: true },
      },
      {
        path: 'manage/queue',
        name: 'MobileManageQueue',
        component: () => import('../views/mobile/ManageQueue.vue'),
        meta: { title: '队列监控', requireRole: 'admin', hidden: true },
      },
      {
        path: 'manage/alert',
        name: 'MobileManageAlert',
        component: () => import('../views/mobile/ManageAlert.vue'),
        meta: { title: '应急停服', requireRole: 'admin', hidden: true },
      },
    ],
  },
  // 404 兜底：未匹配路由统一回到审核页，避免白屏
  { path: '/:pathMatch(.*)*', redirect: '/review' },
]

const router = createRouter({
  // 应用前缀唯一来源见 utils/appPath：生产 Funnel --set-path /news/ 与 dev 代理共用
  history: createWebHistory(APP_BASE),
  routes,
})

// 全局守卫：登录校验 + 角色校验
router.beforeEach((to, from, next) => {
  const role = localStorage.getItem('admin_role')

  // I59：跨端切换提示只在落点页有效。离开落点（含点「仍要查看原页面」）后清掉，
  // 否则几天后回到别的页面还会冒出一条与当前页面无关的「已自动切换」。
  const staleNotice = readCrossEndNotice(sessionStorage)
  if (shouldClearCrossEndNotice(staleNotice, to.path)) clearCrossEndNotice(sessionStorage)

  // 公开页面直接放行
  if (to.meta.public) {
    next()
    return
  }

  // 未登录跳转登录页（移动端走 /m/login，PC 走 /login，互不影响）
  // NFR-M103：token 存于 HttpOnly Cookie（JS 不可读），以 role 作为已登录代理态
  //
  // T02511（FR-UX-602）：带上 `?redirect=`，登录成功后回到用户原本要点开的那一页。
  // 此前深链（如别人分享的 `/review?tab=approved&page=3`）在会话过期后一律被丢到首页，
  // 「链接失效」的错觉就是这么来的。redirect 的合法性由登录页 sanitizeRedirect 收口。
  if (!role) {
    const onMobile = isMobilePath(to.path)
    const loginPath = onMobile ? '/m/login' : '/login'
    next({ path: loginPath, query: { redirect: to.fullPath } })
    return
  }

  // 角色校验（工作流监控仅 admin 可访问）
  if (to.meta.requireRole === 'admin' && role !== 'admin') {
    ElMessage.error('仅管理员可访问')
    next(false)
    return
  }

  // T02511（FR-UX-602）：跨端深链在**导航阶段**就换到对面同名页。
  // 这件事原来只在 App.vue 挂载后做，实测有两个坑：
  // ① App.vue 挂载早于首次导航解析完，此时 route.path 还是 '/'，深链被算成根路径；
  // ② 目标页自己也会 replace query（移动端审核列表就是），会把那次重定向**取消**，
  //    于是桌面打开 `/m/review?workflow_id=9` 停在移动端外壳出不来。
  // 守卫里 to.path 已经是解析完的目标，且早于任何组件挂载，两个坑都不存在。
  // 登录页（meta.public）不在这里换端——它由 App.vue 按视口处理，避免与 redirect 参数互相打乱。
  // 端归属走 isMobilePath：`startsWith('/m')` 会把 PC 的 `/materials`、`/maintenance` 误判成移动端。
  const onMobileRoute = isMobilePath(to.path)
  // I59：带 `mode=` 的回链必须在这里就生效——App.vue 的 watcher 在导航解析之后才跑，
  // 晚一步就会先用旧模式判定一次，把「回原页面」的链接再切回当前端（点了没反应）。
  const qMode = to.query.mode
  if (qMode === 'mobile' || qMode === 'desktop' || qMode === 'auto') setForcedMode(qMode)
  const wantMobile = resolveMode()
  if (wantMobile !== onMobileRoute) {
    const target = crossEndTarget(to.path, to.query, wantMobile ? 'mobile' : 'desktop')
    if (target?.path && target.path !== to.path) {
      // I59：换端后在落点页提示一次，并给出「仍要查看原页面」的带 mode 回链
      saveCrossEndNotice(
        sessionStorage,
        buildCrossEndNotice(to.path, to.query, target.path),
      )
      next({ path: target.path, query: target.query })
      return
    }
  }

  next()
})

export default router
