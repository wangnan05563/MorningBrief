/**
 * 关于页专项 UI 回归（2026-11-22）
 *
 * 真实页面 + 只读接口 mock，覆盖：
 * 1. 页面标题层级与资源入口的键盘可达性；
 * 2. 检查更新六态的可见文案与读屏播报；
 * 3. 元信息接口失败时的页内错误与重试；
 * 4. 开源软件声明的对话框语义、搜索空态与内部滚动；
 * 5. 1024 窄桌面下的版式与按钮宽度；
 * 6. 元信息加载骨架；
 * 7. 768 视口跨端落点；
 * 8. 页脚免责声明与空搜索显式清空。
 */
import { test, expect } from '@playwright/test'
import { setLoginState } from './helpers/mock'

const ABOUT_INFO = '**/admin/api/v1/about'
const CHECK = '**/admin/api/v1/about/check-update**'
const REPO = 'https://github.com/wangnan05563/MorningBrief'

const ok = (data) => ({ code: 0, message: 'ok', data })

function contrastRatio(rgbA, rgbB) {
  const parse = (rgb) => {
    const m = rgb.match(/(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/)
    if (!m) throw new Error(`无法解析颜色：${rgb}`)
    return [Number(m[1]), Number(m[2]), Number(m[3])]
  }
  const luminance = (rgb) => {
    const channels = parse(rgb).map((v) => {
      const c = v / 255
      return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
    })
    return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
  }
  const a = luminance(rgbA)
  const b = luminance(rgbB)
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}

async function expectReadable(locator) {
  await locator.waitFor({ state: 'visible' })
  // 检查更新按钮在请求返回后会重建一次；等一帧再取色，避免拿到过渡态的空 color
  const colors = await locator.evaluate(async (el) => {
    await new Promise((r) => setTimeout(r, 150))
    return {
      color: getComputedStyle(el).color,
      backgroundColor: getComputedStyle(el).backgroundColor,
    }
  })
  expect(contrastRatio(colors.color, colors.backgroundColor)).toBeGreaterThanOrEqual(4.5)
}

const baseInfo = {
  product: 'MorningBrief',
  version: 'v1.0.20260921.003',
  build_date: '2026-09-21',
  git_sha: 'abc1234',
  python: '3.12.0',
  platform: 'windows',
  repo_url: REPO,
  docs_enabled: true,
}

const remoteCheck = (overrides = {}) => ({
  current: 'v1.0.20260921.003',
  latest: 'v1.0.20260921.003',
  has_update: false,
  release_url: `${REPO}/releases`,
  checked_at: '2026-10-19T10:00:00',
  source: 'remote',
  published_at: '2026-09-21T00:00:00',
  ...overrides,
})

async function mockAbout(page, { info = {}, check = remoteCheck() } = {}) {
  await page.route(ABOUT_INFO, (route) =>
    route.fulfill({ status: 200, json: ok({ ...baseInfo, ...info }) }),
  )
  await page.route(CHECK, (route) => route.fulfill({ status: 200, json: ok(check) }))
}

async function openAbout(page, width = 1440, height = 900) {
  await page.setViewportSize({ width, height })
  await setLoginState(page, 'admin')
  await page.goto('/about', { waitUntil: 'load' })
  await expect(page.locator('.about-page')).toBeVisible({ timeout: 30_000 })
  await expect(page.locator('.menu-card')).toBeVisible({ timeout: 30_000 })
  // 首屏 splash 覆盖层会拦截点击；Layout 的静默检查在挂载后约 1.5s 才弹更新提醒，
  // 两者都比页面主体晚，必须等它们结束再操作。
  await page.waitForSelector('#app-splash', { state: 'detached', timeout: 10_000 }).catch(() => {})
  await page.waitForTimeout(2000)
  await dismissNudge(page)
}

async function dismissNudge(page) {
  // Layout 启动时的静默检查发现新版本会弹「去更新/稍后」模态，会挡住整页
  const nudge = page.locator('.el-message-box').filter({ hasText: '发现新版本' })
  if (await nudge.isVisible().catch(() => false)) {
    await nudge.getByRole('button', { name: '稍后' }).click()
    await expect(nudge).toBeHidden()
  }
}

const menuItem = (page, text) => page.locator('.menu-item', { hasText: text })
const copyBtn = (page) => page.getByRole('button', { name: '复制版本号', exact: true })
const checkBtn = (page, name = '检查更新') => page.getByRole('button', { name, exact: true })

test.describe('关于页 UI 评审回归', () => {
  test.beforeEach(async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(document, 'hidden', { get: () => false, configurable: true })
      Object.defineProperty(document, 'visibilityState', { get: () => 'visible', configurable: true })
      window.__opened = []
      window.open = (url) => {
        window.__opened.push(url)
        return null
      }
    })
  })

  test('标题层级、资源入口语义与键盘可达', async ({ page }) => {
    await mockAbout(page)
    await openAbout(page)

    const h1 = page.locator('h1')
    await expect(h1).toHaveCount(1)
    await expect(h1).toHaveText('关于')
    await expect(h1).toHaveCSS('width', '1px')

    const headings = await page.locator('.about-page h1, .about-page h2').evaluateAll((els) =>
      els.map((el) => ({ tag: el.tagName, text: el.innerText.trim() })),
    )
    expect(headings).toEqual([
      { tag: 'H1', text: '关于' },
      { tag: 'H2', text: '版本与更新' },
      { tag: 'H2', text: '系统信息' },
      { tag: 'H2', text: '资源入口' },
    ])
    await expect(page.getByRole('region', { name: '版本与更新' })).toHaveCount(1)
    await expect(page.getByRole('region', { name: '系统信息' })).toHaveCount(1)
    await expect(page.getByRole('region', { name: '资源入口' })).toHaveCount(1)

    const items = page.locator('.menu-item')
    await expect(items).toHaveCount(6)
    const tags = await items.evaluateAll((els) => els.map((el) => el.tagName))
    expect(tags).toEqual(['A', 'BUTTON', 'A', 'A', 'A', 'A'])
    const tabIndexes = await items.evaluateAll((els) => els.map((el) => el.tabIndex))
    expect(tabIndexes).toEqual([0, 0, 0, 0, 0, 0])

    await expect(menuItem(page, '帮助文档')).toHaveAttribute('href', /\/news\/help$/)
    await expect(menuItem(page, '开源软件声明')).toHaveAttribute('aria-haspopup', 'dialog')
    await expect(menuItem(page, '项目主页')).toHaveAttribute('href', REPO)
    await expect(menuItem(page, '项目主页')).toHaveAttribute('target', '_blank')

    await expect(copyBtn(page)).toContainText('复制')
    await expect(checkBtn(page)).toContainText('检查更新')
    expect((await copyBtn(page).boundingBox()).width).toBeGreaterThan(60)
    expect((await checkBtn(page).boundingBox()).width).toBeGreaterThan(80)
    await expectReadable(copyBtn(page))
    await expectReadable(checkBtn(page))

    // 免责声明必须直接可见，不能只活在 hover tooltip 里
    await expect(page.locator('.footer-disclaimer')).toHaveText(
      '本工具仅供个人研究学习，详见 README 中的「风险免责」',
    )
    await expect(page.locator('.footer .el-tooltip__trigger')).toHaveCount(0)

    // 从第一个入口开始只按键盘，六个入口都能拿到焦点；开源声明还能回车打开
    await menuItem(page, '帮助文档').focus()
    await expect(menuItem(page, '帮助文档')).toBeFocused()
    for (const text of ['开源软件声明', '项目主页', '版本发布', '报告问题', 'API 文档']) {
      await page.keyboard.press('Tab')
      await expect(menuItem(page, text)).toBeFocused()
    }
    await menuItem(page, '开源软件声明').focus()
    await page.keyboard.press('Enter')
    await expect(page.getByRole('dialog', { name: '开源软件声明' })).toBeVisible()

    // 站内入口仍走 SPA 路由，不能因为改成 <a> 就整页刷新或跳到未带 base 的地址
    await page.getByRole('button', { name: '关闭此对话框' }).click()
    await menuItem(page, '帮助文档').click()
    await expect(page).toHaveURL(/\/news\/help$/)
    await expect(page.locator('[data-guide="help-page"]')).toBeVisible({ timeout: 30_000 })
  })

  test('检查更新：loading 与最新都有可见文案和状态播报', async ({ page }) => {
    await mockAbout(page)
    await page.unroute(CHECK)
    await page.route(CHECK, async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 500))
      await route.fulfill({ status: 200, json: ok(remoteCheck()) })
    })
    await openAbout(page)

    await checkBtn(page).click()
    await expect(checkBtn(page, '检查中…')).toBeVisible()
    await expect(checkBtn(page, '检查中…')).toContainText('检查中…')
    await expect(page.getByTestId('update-announcement')).toHaveText('正在检查更新')

    await expect(checkBtn(page, '已是最新')).toBeVisible({ timeout: 10_000 })
    await expect(checkBtn(page, '已是最新')).toContainText('已是最新')
    await expect(page.getByTestId('update-announcement')).toHaveText('已是最新版本')
    await expectReadable(checkBtn(page, '已是最新'))

    // 三秒后回到 idle，主按钮仍可见文字，不是纯图标
    await expect(checkBtn(page)).toBeVisible({ timeout: 10_000 })
    await expect(checkBtn(page)).toContainText('检查更新')
  })

  test('有新版本：立即更新/查看详情都有可见文案，详情打开 Release', async ({ page }) => {
    await mockAbout(page, {
      check: remoteCheck({ latest: 'v9.9.9', has_update: true, release_url: `${REPO}/releases/tag/v9.9.9` }),
    })
    await openAbout(page)
    await checkBtn(page).click()
    await dismissNudge(page)

    const newer = page.getByRole('button', { name: /立即更新/ })
    await expect(newer).toBeVisible({ timeout: 15_000 })
    await expect(newer).toContainText('立即更新')
    expect((await newer.boundingBox()).width).toBeGreaterThan(80)

    // Layout 的静默检查比页面挂载晚，可能在此刻才弹「发现新版本」遮挡点击
    await page.waitForTimeout(2000)
    await dismissNudge(page)

    const detail = page.getByRole('button', { name: '查看详情', exact: true })
    await expect(detail).toContainText('查看详情')
    await detail.click()
    expect(await page.evaluate(() => window.__opened)).toEqual([`${REPO}/releases/tag/v9.9.9`])
    await expect(page.getByTestId('update-announcement')).toHaveText('发现新版本 v9.9.9')
  })

  test('无法确认与服务异常：给出可读重试文案，绝不谎报已是最新', async ({ page }) => {
    await mockAbout(page, {
      check: {
        ...remoteCheck(),
        source: 'local',
        reason: 'rate_limited',
        error: '更新服务访问受限（GitHub 频率限制），请稍后重试',
      },
    })
    await openAbout(page)
    await checkBtn(page).click()

    await expect(checkBtn(page, '无法确认，点击重试')).toContainText('重试检查')
    await expectReadable(checkBtn(page, '无法确认，点击重试'))
    await expect(page.locator('.update-hint')).toHaveText(
      '更新服务访问受限（GitHub 频率限制），请稍后重试',
    )
    await expect(page.getByTestId('update-announcement')).toHaveText(
      '无法确认是否有新版本：更新服务访问受限（GitHub 频率限制），请稍后重试',
    )
    await expect(checkBtn(page, '已是最新')).toHaveCount(0)

    // 同一路由改成 500：错误态按钮同样必须有文字，且重试能回到正常检查
    await page.unroute(CHECK)
    let fail = true
    await page.route(CHECK, (route) => {
      if (fail) {
        fail = false
        return route.fulfill({ status: 500, json: { code: 500, message: 'boom' } })
      }
      return route.fulfill({ status: 200, json: ok(remoteCheck()) })
    })
    await page.getByRole('button', { name: '无法确认，点击重试' }).click()
    await expect(checkBtn(page, '服务异常，点击重试')).toContainText('重试检查')
    await expectReadable(checkBtn(page, '服务异常，点击重试'))
    await checkBtn(page, '服务异常，点击重试').click()
    await expect(checkBtn(page, '已是最新')).toBeVisible({ timeout: 10_000 })
  })

  test('元信息未返回时显示骨架，不先闪兜底值', async ({ page }) => {
    let releaseAbout
    await page.route(ABOUT_INFO, async (route) => {
      await new Promise((resolve) => { releaseAbout = resolve })
      await route.fulfill({ status: 200, json: ok(baseInfo) })
    })
    await page.route(CHECK, (route) => route.fulfill({ status: 200, json: ok(remoteCheck()) }))
    await page.setViewportSize({ width: 1440, height: 900 })
    await setLoginState(page, 'admin')
    await page.goto('/about', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.about-page')).toBeVisible({ timeout: 30_000 })

    await expect(page.getByTestId('about-brand-skeleton')).toBeVisible()
    await expect(page.getByTestId('about-meta-skeleton')).toBeVisible()
    await expect(page.locator('.version-label')).toHaveCount(0)

    releaseAbout()
    await expect(page.locator('.version-label')).toHaveText('版本：v1.0.20260921.003')
    await expect(page.getByTestId('about-brand-skeleton')).toHaveCount(0)
    await expect(page.getByTestId('about-meta-skeleton')).toHaveCount(0)
  })

  test('768 视口按跨端规则进入移动端，不渲染桌面 About', async ({ page }) => {
    await page.setViewportSize({ width: 768, height: 900 })
    await setLoginState(page, 'admin')
    await page.goto('/about', { waitUntil: 'domcontentloaded' })
    await expect(page).toHaveURL(/\/news\/m\/home/, { timeout: 30_000 })
    await expect(page.locator('.about-page')).toHaveCount(0)
    await expect(page.locator('.m-home')).toBeVisible({ timeout: 30_000 })
  })

  test('元信息接口失败：页内持久说明、兜底值和重试恢复', async ({ page }) => {
    let infoCalls = 0
    await page.route(ABOUT_INFO, (route) => {
      infoCalls += 1
      if (infoCalls === 1) {
        return route.fulfill({ status: 500, json: { code: 500, message: 'Network Error' } })
      }
      return route.fulfill({ status: 200, json: ok(baseInfo) })
    })
    await page.route(CHECK, (route) => route.fulfill({ status: 200, json: ok(remoteCheck()) }))
    await openAbout(page)

    const error = page.getByTestId('about-error')
    await expect(error).toBeVisible()
    await expect(error).toHaveAttribute('role', 'alert')
    await expect(error).toContainText('系统元信息加载失败')
    await expect(page.locator('.version-label')).toHaveText('版本：--')
    await expect(page.locator('.menu-item')).toHaveCount(2)
    // 页内已有错误条，不应再叠一条转瞬即逝的全局 Network Error toast
    await expect(page.locator('.el-message').filter({ hasText: 'Network Error' })).toHaveCount(0)

    await error.getByRole('button', { name: '重试' }).click()
    await expect(error).toBeHidden()
    await expect(page.locator('.version-label')).toHaveText('版本：v1.0.20260921.003')
    await expect(page.locator('.menu-item')).toHaveCount(6)
  })

  test('开源软件声明：对话框语义、搜索标签、空态播报与内部滚动', async ({ page }) => {
    await mockAbout(page)
    await openAbout(page)
    await menuItem(page, '开源软件声明').click()

    const dialog = page.getByRole('dialog', { name: '开源软件声明' })
    await expect(dialog).toBeVisible()
    await expect(dialog).toHaveAttribute('aria-modal', 'true')

    const search = page.getByRole('textbox', { name: '搜索依赖名或许可证' })
    await expect(search).toBeVisible()
    await expect(search).toHaveAttribute('placeholder', '搜索依赖名 / 许可证…')
    await expect(page.locator('.license-item')).toHaveCount(47)

    const list = page.locator('.license-list')
    const metrics = await list.evaluate((el) => ({
      clientHeight: el.clientHeight,
      scrollHeight: el.scrollHeight,
      overflowY: getComputedStyle(el).overflowY,
    }))
    expect(metrics.scrollHeight).toBeGreaterThan(metrics.clientHeight)
    expect(metrics.overflowY).toBe('auto')

    await search.fill('zzzz-no-match')
    const empty = page.locator('.license-empty')
    await expect(empty).toBeVisible()
    await expect(empty).toHaveAttribute('role', 'status')
    await expect(empty).toContainText('未找到匹配的依赖')
    await expect(page.locator('.license-item')).toHaveCount(0)

    // 空态不只报「没找到」，还给一条显式出口，省得用户自己猜怎么恢复
    const clear = page.getByTestId('license-empty-clear')
    await expect(clear).toHaveText('清空搜索')
    await clear.click()
    await expect(search).toHaveValue('')
    await expect(page.locator('.license-item')).toHaveCount(47)
    await expect(empty).toHaveCount(0)

    await search.fill('')
    await expect(page.locator('.license-item')).toHaveCount(47)
    await expect(page.getByRole('button', { name: '关闭此对话框' })).toBeVisible()
  })

  test('1024 视口：页面无横向溢出，更新按钮与声明弹窗完整落在视口', async ({ page }) => {
    await mockAbout(page, {
      check: remoteCheck({ latest: 'v9.9.9', has_update: true, release_url: `${REPO}/releases/tag/v9.9.9` }),
    })
    await openAbout(page, 1024, 900)
    // About 挂载 5 秒后会自动 performCheck；idle 的「检查更新」按钮会在点击过程中
    // 被 newer 态替换，点击会 detached。这里直接等自动检查后的 newer 态，布局断言不变。
    const newer = page.getByRole('button', { name: /立即更新/ })
    await expect(newer).toBeVisible({ timeout: 15_000 })
    await dismissNudge(page)

    const pageBox = await page.locator('.about-page').boundingBox()
    expect(pageBox.x).toBeGreaterThanOrEqual(0)
    expect(pageBox.x + pageBox.width).toBeLessThanOrEqual(1024)
    const overflow = await page.evaluate(() => ({
      scrollWidth: document.documentElement.scrollWidth,
      clientWidth: document.documentElement.clientWidth,
    }))
    expect(overflow.scrollWidth).toBe(overflow.clientWidth)

    const newerBox = await newer.boundingBox()
    expect(newerBox.x).toBeGreaterThanOrEqual(0)
    expect(newerBox.x + newerBox.width).toBeLessThanOrEqual(1024)
    await expect(page.getByRole('button', { name: '查看详情', exact: true })).toContainText('查看详情')

    await menuItem(page, '开源软件声明').click()
    const dialog = page.getByRole('dialog', { name: '开源软件声明' })
    await expect(dialog).toBeVisible()
    const box = await dialog.boundingBox()
    expect(box.x).toBeGreaterThanOrEqual(0)
    expect(box.x + box.width).toBeLessThanOrEqual(1024)
    await expect(page.getByRole('textbox', { name: '搜索依赖名或许可证' })).toBeVisible()
  })

  test('operator 不露出关于入口，深链被角色门禁拦截', async ({ page }) => {
    await setLoginState(page, 'operator')
    // 帮助页是纯静态页，不拉业务接口；避免 operator 的测试 token 被 401 清掉后看不到侧栏
    await page.goto('/help', { waitUntil: 'domcontentloaded' })
    await expect(page.locator('.sidebar-menu')).toBeVisible({ timeout: 30_000 })

    // 后端 About 元信息仅 admin 可读；运营看到入口只会拿到兜底错误页，菜单必须同步隐藏
    await expect(page.locator('.sidebar-menu').getByText('关于', { exact: true })).toHaveCount(0)

    // 深链会被 vue-router 取消导航，Playwright 侧可能表现为 ERR_ABORTED；
    // 测试 token 在整轮套件中还可能被 401 清掉转登录页。两条路径都属拦截，
    // 这里只锁最关键的不变量：关于页内容绝不能渲染。
    await page.goto('/about', { waitUntil: 'domcontentloaded' }).catch(() => {})
    await expect(page.locator('.about-page')).toHaveCount(0)
  })
})
