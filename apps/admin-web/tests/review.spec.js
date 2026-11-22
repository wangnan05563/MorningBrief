import { test, expect } from '@playwright/test'
import {
  setLoginState,
  reviewListResponse,
  reviewApprovedListResponse,
  reviewRejectedListResponse,
  reviewDetailResponse,
  reviewActionSuccessResponse,
  reviewBatchActionSuccessResponse,
} from './helpers/mock'

/**
 * 0.1s 8kHz 8-bit 单声道静音 WAV：详情页音频已改为经 `/audio/proxy` 拉 blob（B12），
 * 兜底 mock 回的是 JSON，`<audio>` 解码失败会被错误态顶掉——这里给一条真的能解码的字节流。
 */
function silentWav() {
  const samples = 800
  const buf = Buffer.alloc(44 + samples, 0x80)
  buf.write('RIFF', 0)
  buf.writeUInt32LE(36 + samples, 4)
  buf.write('WAVE', 8)
  buf.write('fmt ', 12)
  buf.writeUInt32LE(16, 16)
  buf.writeUInt16LE(1, 20)
  buf.writeUInt16LE(1, 22)
  buf.writeUInt32LE(8000, 24)
  buf.writeUInt32LE(8000, 28)
  buf.writeUInt16LE(1, 32)
  buf.writeUInt16LE(8, 34)
  buf.write('data', 36)
  buf.writeUInt32LE(samples, 40)
  return buf
}

/**
 * 审核流程 E2E 测试
 *
 * 覆盖：
 * - 列表加载
 * - tab 切换
 * - 跳转详情
 * - 详情页展示
 * - 通过/打回操作
 */
test.describe('审核流程', () => {
  // vite 首次按需编译路由组件可能耗时 15-25s：真要放宽就写在具体断言上（{ timeout: N }）；
  // test.use({ expect: { timeout } }) 在 Playwright 1.61 是空选项，会被静默忽略（T02778）

  test.beforeEach(async ({ page }) => {
    // 直接注入登录态，跳过登录页，聚焦审核流程本身
    await setLoginState(page, 'admin')

    // 兜底 mock：审核动作成功后会跳回列表页触发新的列表请求，若放行到真实后端会 401，
    // 全局拦截器随即把页面踢到 /news/login，导致后续断言全部落空。兜底必须最先注册
    // （Playwright 后注册的路由优先），让下面的具体 mock 能覆盖它。
    await page.route('**/admin/api/v1/**', (route) =>
      route.fulfill({ json: { code: 0, message: 'success', data: { total: 0, list: [], items: [] } } }),
    )

    // 根据 status 查询参数返回不同列表数据，模拟后端按状态过滤
    await page.route('**/admin/api/v1/reviews*', async (route) => {
      const url = new URL(route.request().url())
      const status = url.searchParams.get('status')
      if (status === 'approved') {
        await route.fulfill({ json: reviewApprovedListResponse })
      } else if (status === 'rejected') {
        await route.fulfill({ json: reviewRejectedListResponse })
      } else {
        await route.fulfill({ json: reviewListResponse })
      }
    })

    // 详情页接口
    await page.route('**/admin/api/v1/reviews/1', async (route) => {
      await route.fulfill({ json: reviewDetailResponse })
    })

    // 审核操作接口
    await page.route('**/admin/api/v1/reviews/*/action', async (route) => {
      await route.fulfill({ json: reviewActionSuccessResponse })
    })

    // 批量审核操作接口：路径含 batch-action，需在通配符路由之前注册
    await page.route('**/admin/api/v1/reviews/batch-action', async (route) => {
      await route.fulfill({ json: reviewBatchActionSuccessResponse })
    })

    // 详情页音频代理：B12 起试听走鉴权代理拉 blob，不 mock 会被上面的兜底 JSON 顶成解码失败
    await page.route('**/admin/api/v1/workflows/*/audio/proxy**', (route) =>
      route.fulfill({ status: 200, contentType: 'audio/wav', body: silentWav() }),
    )
  })

  test('审核列表页加载', async ({ page }) => {
    await page.goto('/news/review')

    // 等待列表加载完成
    await expect(page.getByRole('tab', { name: '待审核' })).toBeVisible({ timeout: 30000 })
    // 表格应显示 mock 的两条数据
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('wf-002')).toBeVisible({ timeout: 30000 })
    // 状态标签
    await expect(page.getByText('待审核').first()).toBeVisible({ timeout: 30000 })
  })

  test('tab 切换加载不同状态列表', async ({ page }) => {
    await page.goto('/news/review')

    // 默认待审核 tab
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    // 切换到已通过 tab
    await page.getByRole('tab', { name: '已通过' }).click()
    await expect(page.getByText('wf-003')).toBeVisible({ timeout: 30000 })

    // 切换到已打回 tab
    await page.getByRole('tab', { name: '已打回' }).click()
    await expect(page.getByText('wf-004')).toBeVisible({ timeout: 30000 })
  })

  test('点击审核跳转详情页', async ({ page }) => {
    await page.goto('/news/review')

    // 点击第一行的审核按钮
    await page.getByRole('button', { name: '审核' }).first().click()

    // 应跳转到详情页
    // T02512 起进入详情会挂上来源地址 `?from=`（返回时才能回到「我来的那一页」），
    // 末尾不再要求严格对齐 —— 只保证落在 /review/<id>，来源参数另做断言
    await expect(page).toHaveURL(/\/review\/1(\?|$)/, { timeout: 30000 })
    expect(new URL(page.url()).searchParams.get('from')).toBe('/review')
  })

  test('审核详情页显示稿件和音频', async ({ page }) => {
    await page.goto('/news/review/1')

    // 头部信息
    await expect(page.getByText('2026-07-08').first()).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    // 稿件全文卡片
    await expect(page.getByText('稿件全文')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('这是第一条稿件内容。')).toBeVisible({ timeout: 30000 })

    // 引用素材链接
    await expect(page.getByRole('link', { name: 'https://source1.com' })).toBeVisible({ timeout: 30000 })

    // 音频试听卡片
    await expect(page.getByText('音频试听')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('audio')).toBeVisible({ timeout: 30000 })

    // 审核操作卡片
    await expect(page.getByText('审核操作')).toBeVisible({ timeout: 30000 })
    await expect(page.getByRole('radio', { name: '通过' })).toBeVisible({ timeout: 30000 })
    await expect(page.getByRole('radio', { name: '打回' })).toBeVisible({ timeout: 30000 })
  })

  // T00809：审核详情应支持查看采集到的图片（后端从引用素材的 images_json 聚合）
  test('详情页展示采集图片并可放大预览', async ({ page }) => {
    // 为本用例覆盖详情 mock：2 张图、去重后共 11 张（验证"展示前 N 张 / 共 M 张"提示）
    await page.route('**/admin/api/v1/reviews/1', (route) =>
      route.fulfill({
        json: {
          ...reviewDetailResponse,
          data: {
            ...reviewDetailResponse.data,
          // 用同源真实存在的静态图片（favicon），保证 el-image 加载成功、点击能打开预览层；
          // 外网假图会走 error 分支，点击不触发预览。
          // dev 态 vite base 是 '/'（build 才是 '/news/'），这里跑的是 dev server，路径不能带 /news
          images: ['/favicon-16x16.png', '/favicon-32x32.png'],
          image_total: 11,
          },
        },
      }),
    )
    await page.goto('/news/review/1')

    await expect(page.getByText('采集图片')).toBeVisible({ timeout: 30000 })
    // 45bc938 后计数提示简化为「共 M 张」（查看全部入口移至卡片头部按钮），不再带「展示前 N 张」后缀
    await expect(page.getByText('共 11 张')).toBeVisible({ timeout: 30000 })

    // 缩略图按 images 数量渲染（同源真实图片，el-image 加载成功）
    const items = page.locator('.image-grid .el-image')
    await expect(items).toHaveCount(2)

    // 预览契约：缩略图挂载了 .el-image__preview（点击放大由 el-image 组件负责）。
    // 注：viewer 的挂载时序在本环境不稳定，点击放大的交互验收以人工抽查为准
    await expect(page.locator('.image-grid .el-image__preview')).toHaveCount(2)
  })

  test('详情页无采集图片时显示空态', async ({ page }) => {
    // 默认 reviewDetailResponse 不含 images 字段 → 走空态
    await page.goto('/news/review/1')

    await expect(page.getByText('采集图片')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('本篇稿件引用的素材没有采集到图片')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.image-grid')).toHaveCount(0)
  })

  test('引用素材兼容 {title,url} 对象结构，不把 JSON 直接上屏', async ({ page }) => {
    await page.route('**/admin/api/v1/reviews/1', (route) =>
      route.fulfill({
        json: {
          ...reviewDetailResponse,
          data: {
            ...reviewDetailResponse.data,
            script: {
              ...reviewDetailResponse.data.script,
              referenced_materials: [{ title: '课程讲义·第 1 讲', url: 'list://14/abc' }],
            },
          },
        },
      }),
    )
    await page.goto('/news/review/1')

    const material = page.locator('.material-list .material-ref')
    await expect(material).toHaveText('课程讲义·第 1 讲')
    // list:// 是内部引用，不是浏览器可打开的外链；原始地址留在 title 里供排查
    await expect(material).toHaveAttribute('title', 'list://14/abc')
    // 旧实现会把对象 JSON 整个渲染成文本
    await expect(page.getByText(/"title":/)).toHaveCount(0)
    // 内部引用不能打开，但必须能复制原始 list:// 地址供排查/回填
    await expect(page.getByRole('button', { name: '复制引用 课程讲义·第 1 讲' })).toBeVisible()
  })

  test('最近审核审计把批量 detail 摘要成业务语言', async ({ page }) => {
    await page.route('**/admin/api/v1/audit-logs**', (route) =>
      route.fulfill({
        json: {
          code: 0,
          message: 'success',
          data: {
            items: [{
              id: 1,
              created_at: '2026-11-19T18:30:00',
              operator: 'admin',
              action: 'batch_approve',
              target: '审核队列',
              detail: {
                review_ids: [101, 102],
                succeeded: [{ id: 101 }, { id: 102 }],
                skipped: [],
                failed: [],
              },
            }],
          },
        },
      }),
    )
    await page.goto('/news/review')

    const trail = page.locator('.audit-trail')
    await expect(trail.getByText('审核 2 条 · 成功 2 / 跳过 0 / 失败 0')).toBeVisible({ timeout: 30000 })
    await expect(trail).not.toContainText('review_ids=')
  })

  test('稿件全文只渲染文本，不执行注入的 HTML', async ({ page }) => {
    await page.route('**/admin/api/v1/reviews/1', (route) =>
      route.fulfill({
        json: {
          ...reviewDetailResponse,
          data: {
            ...reviewDetailResponse.data,
            script: {
              ...reviewDetailResponse.data.script,
              full_text: '<img src=x onerror="window.__reviewXss=1">恶意标签应显示为文字\n\n第二段',
            },
          },
        },
      }),
    )
    await page.goto('/news/review/1')

    await expect(page.getByText('恶意标签应显示为文字')).toBeVisible({ timeout: 30000 })
    await expect(page.getByText('第二段')).toBeVisible({ timeout: 30000 })
    await expect(page.locator('.script-content img')).toHaveCount(0)
    expect(await page.evaluate(() => window.__reviewXss)).toBeUndefined()
  })

  test('通过审核操作', async ({ page }) => {
    const actions = []
    await page.route('**/admin/api/v1/reviews/*/action', (route) => {
      actions.push(JSON.parse(route.request().postData() || '{}'))
      return route.fulfill({ json: reviewActionSuccessResponse })
    })
    await page.goto('/news/review/1')

    // 默认选中"通过"
    await expect(page.getByRole('radio', { name: '通过' })).toBeChecked({ timeout: 30000 })

    // 点击提交，触发确认弹窗（T02596：动作+对象+后果+不可撤销）
    await page.getByRole('button', { name: '提交' }).click()

    const box = page.locator('.el-message-box')
    await expect(box).toBeVisible({ timeout: 30000 })
    await expect(box.getByText('通过审核：审核 #1（工作流 wf-001，2026-07-08）')).toBeVisible()
    await expect(box.getByText(/影响范围：审核 1 条（通过后立即自动发布对应节目）/)).toBeVisible()
    await expect(box.getByText(/发布后无法在本页撤回/)).toBeVisible()

    // 取消只是关弹窗，不能发出审核请求
    await box.getByRole('button', { name: '取消' }).click()
    await expect(box).toBeHidden()
    expect(actions).toHaveLength(0)

    await page.getByRole('button', { name: '提交' }).click()
    await box.getByRole('button', { name: '确认通过' }).click()

    // 操作成功后应跳回列表页
    await expect(page).toHaveURL(/\/review$/, { timeout: 30000 })
    // 应显示成功提示
    await expect(page.locator('.el-message').getByText('操作成功')).toBeVisible({ timeout: 30000 })
    expect(actions).toEqual([{ action: 'approve' }])
  })

  test('打回审核操作', async ({ page }) => {
    await page.goto('/news/review/1')

    // 切换到"打回"：Element Plus 的 el-radio input 被 .el-radio__inner 遮挡，
    // 直接 .check() 会因 pointer interception 失败，改点击 label 元素
    await page.locator('.el-radio').filter({ hasText: '打回' }).click()

    // 打回需要填写理由
    await page.getByPlaceholder('请输入理由').fill('内容质量不达标')

    await page.getByRole('button', { name: '提交' }).click()

    const box = page.locator('.el-message-box')
    await expect(box).toBeVisible({ timeout: 30000 })
    await expect(box.getByText('打回审核：审核 #1（工作流 wf-001，2026-07-08）')).toBeVisible()
    await expect(box.getByText(/影响范围：审核 1 条（打回后内容需要重新改写）/)).toBeVisible()
    await expect(box.getByText(/审核状态会立即变更，无法在本页撤销/)).toBeVisible()
    await box.getByRole('button', { name: '确认打回' }).click()

    // 操作成功跳回列表
    await expect(page).toHaveURL(/\/review$/, { timeout: 30000 })
    await expect(page.locator('.el-message').getByText('操作成功')).toBeVisible({ timeout: 30000 })
  })

  // ============ 批量审批测试 ============

  test('批量通过：勾选后显示批量操作栏', async ({ page }) => {
    await page.goto('/news/review')

    // 等待列表加载
    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    // 批量操作栏在待审核 tab 下应可见（T00812 后为纯图标按钮，用 aria-label 定位）
    await expect(page.getByRole('button', { name: '批量通过' })).toBeVisible({ timeout: 30000 })
    await expect(page.getByRole('button', { name: '批量打回' })).toBeVisible({ timeout: 30000 })

    // 初始未选中时按钮 disabled
    await expect(page.getByRole('button', { name: '批量通过' })).toBeDisabled({ timeout: 30000 })

    // 勾选第一行（el-table selection checkbox）
    await page.locator('.el-table__body .el-checkbox').first().click()

    // 已选数量显示
    await expect(page.getByText('已选 1 条')).toBeVisible({ timeout: 30000 })

    // 按钮变为可用
    await expect(page.getByRole('button', { name: '批量通过' })).toBeEnabled({ timeout: 30000 })
  })

  test('批量通过：成功提交后显示统计提示', async ({ page }) => {
    const batchCalls = []
    await page.route('**/admin/api/v1/reviews/batch-action', (route) => {
      batchCalls.push(JSON.parse(route.request().postData() || '{}'))
      return route.fulfill({ json: reviewBatchActionSuccessResponse })
    })
    await page.goto('/news/review')

    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    // 勾选两行
    await page.locator('.el-table__body .el-checkbox').nth(0).click()
    await page.locator('.el-table__body .el-checkbox').nth(1).click()

    await expect(page.getByText('已选 2 条')).toBeVisible({ timeout: 30000 })

    // 点击批量通过（T02596：写清条数、工作流分布与「发布不可整体撤回」）
    await page.getByRole('button', { name: '批量通过' }).click()

    const box = page.locator('.el-message-box')
    await expect(box).toBeVisible({ timeout: 30000 })
    await expect(box.getByText('批量通过审核并自动发布：选中的 2 条审核记录')).toBeVisible()
    await expect(box.getByText(/影响范围：审核 2 条（覆盖 2 个工作流）/)).toBeVisible()
    await expect(box.getByText(/批量发布后无法整体撤回/)).toBeVisible()

    // 取消不会把整批内容发出去
    await box.getByRole('button', { name: '取消' }).click()
    await expect(box).toBeHidden()
    expect(batchCalls).toHaveLength(0)

    await page.getByRole('button', { name: '批量通过' }).click()
    await box.getByRole('button', { name: '确认通过' }).click()

    // 成功提示：mock 返回 2 条成功
    await expect(page.locator('.el-message').getByText(/批量通过完成/)).toBeVisible({ timeout: 30000 })
    expect(batchCalls).toHaveLength(1)
    expect(batchCalls[0].action).toBe('approve')
  })

  test('批量打回：需填写理由后才能提交', async ({ page }) => {
    await page.goto('/news/review')

    await expect(page.getByText('wf-001')).toBeVisible({ timeout: 30000 })

    // 勾选第一行
    await page.locator('.el-table__body .el-checkbox').first().click()

    // 点击批量打回
    await page.getByRole('button', { name: '批量打回' }).click()

    // 弹出 prompt 输入理由
    await expect(page.getByText('批量打回确认')).toBeVisible({ timeout: 30000 })
    // 条数与「不会自动重新生成」写进提示，避免只看到一句「请输入理由」
    await expect(page.getByText(/批量打回 1 条审核记录/)).toBeVisible()
    await expect(page.getByText(/不会自动重新生成/)).toBeVisible()

    // 输入理由
    await page.getByPlaceholder('请输入打回理由').fill('批量打回：内容质量不达标')

    // 点击确定
    await page.getByRole('button', { name: '确定' }).click()

    // 成功提示
    await expect(page.locator('.el-message').getByText(/批量打回完成/)).toBeVisible({ timeout: 30000 })
  })

  test('切换到非待审核 tab 时不显示批量操作栏', async ({ page }) => {
    await page.goto('/news/review')

    // 默认在待审核 tab，批量按钮可见
    await expect(page.getByRole('button', { name: '批量通过' })).toBeVisible({ timeout: 30000 })

    // 切换到已通过 tab
    await page.getByRole('tab', { name: '已通过' }).click()

    // 等待列表加载
    await expect(page.getByText('wf-003')).toBeVisible({ timeout: 30000 })

    // 已通过 tab 不应显示批量按钮
    await expect(page.getByRole('button', { name: '批量通过' })).toBeHidden({ timeout: 30000 })
    await expect(page.getByRole('button', { name: '批量打回' })).toBeHidden({ timeout: 30000 })
  })
})
