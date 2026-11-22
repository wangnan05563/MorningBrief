import { test, expect } from '@playwright/test'
import dayjs from 'dayjs'
import { setLoginState } from './helpers/mock'

const now = new Date()
const YM = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
const MONTH_LABEL = dayjs(`${YM}-01`).format('YYYY 年 M 月')
const NEXT_YM = dayjs(`${YM}-01`).add(1, 'month').format('YYYY-MM')
const NEXT_LABEL = dayjs(`${NEXT_YM}-01`).format('YYYY 年 M 月')

function scheduleOf(placements) {
  return { code: 0, message: 'success', data: { placements } }
}

function placement(name, position, start, end) {
  return { id: 1, material_name: name, position, start_date: start, end_date: end, enabled: 1, status: 'active' }
}

async function openSchedule(page, handler) {
  await setLoginState(page)
  await page.route('**/admin/api/v1/ads/schedule**', handler)
  await page.goto('/ads/schedule', { waitUntil: 'domcontentloaded' })
  await page.waitForSelector('[data-guide="ads-schedule-calendar"]', { timeout: 30000 })
}

test.describe('排期日历 UI 评审回归', () => {
  test('首屏只请求一次排期；月份选择器与日历标题同格式且有可访问名称', async ({ page }) => {
    let calls = 0
    await openSchedule(page, (route) => {
      calls += 1
      route.fulfill({ json: scheduleOf([]) })
    })

    await expect(page.locator('.el-calendar__title')).toHaveText(MONTH_LABEL)
    const picker = page.locator('.ad-schedule .el-date-editor input')
    await expect(picker).toHaveValue(MONTH_LABEL)
    await expect(picker).toHaveAttribute('aria-label', '选择月份')

    await page.waitForTimeout(1500)
    expect(calls, '首屏重复拉取会白白增加一次接口耗时').toBe(1)
  })

  test('空月不铺满「开头—/中间—/结尾—」，只保留空月提示与干净日期网格', async ({ page }) => {
    await openSchedule(page, (route) => route.fulfill({ json: scheduleOf([]) }))

    await expect(page.locator('.month-empty-hint')).toContainText(`${MONTH_LABEL} 暂无排期`)
    await expect(page.getByRole('link', { name: '去投放规则新建投放' })).toHaveAttribute('href', /ads\/placements/)
    await expect(page.locator('.ad-schedule .slot')).toHaveCount(0)
    await expect(page.locator('[data-guide="ads-schedule-calendar"]')).toBeVisible()
    await expect(page.locator('.ad-schedule .date-cell')).toHaveCount(35)
  })

  test('有排期的月份仍逐格显示三个广告位，空月提示不出现', async ({ page }) => {
    await openSchedule(page, (route) => route.fulfill({
      json: scheduleOf([
        placement('评审广告A·秋季新品30秒版', 'head', `${YM}-01`, `${YM}-05`),
        placement('评审广告B', 'mid', `${YM}-01`, `${YM}-05`),
      ]),
    }))

    await expect(page.locator('.month-empty-hint')).toHaveCount(0)
    const head = page.locator('.slot-head').filter({ hasText: '评审广告A' }).first()
    await expect(head).toBeVisible()
    await expect(head.locator('.slot-name')).toHaveAttribute('title', '评审广告A·秋季新品30秒版')
    await expect(page.locator('.slot-mid').filter({ hasText: '评审广告B' }).first()).toBeVisible()
    await expect(page.locator('.slot').first()).toBeVisible()

    // 日历格只能显示主显一条；点日期打开当天全部广告位的投放明细
    await page.locator(`[data-day="${YM}-01"]`).click()
    const drawer = page.locator('.el-drawer')
    await expect(drawer).toBeVisible()
    await expect(drawer.locator('.el-drawer__title')).toContainText('投放明细')
    await expect(drawer).toContainText('评审广告A·秋季新品30秒版')
    await expect(drawer).toContainText('评审广告B')
  })

  test('快速切月：旧月份的慢响应不能覆盖新月份数据', async ({ page }) => {
    await setLoginState(page)
    await page.route('**/admin/api/v1/ads/schedule**', async (route) => {
      const month = new URL(route.request().url()).searchParams.get('month')
      if (month === YM) {
        // 11 月请求故意慢回，模拟用户在响应前就切到 12 月
        await new Promise((resolve) => setTimeout(resolve, 900))
        return route.fulfill({
          json: scheduleOf([placement('十一月旧数据', 'head', `${YM}-01`, `${YM}-05`)]),
        })
      }
      return route.fulfill({
        json: scheduleOf([placement('十二月新数据', 'head', `${NEXT_YM}-01`, `${NEXT_YM}-05`)]),
      })
    })

    await page.goto('/ads/schedule', { waitUntil: 'domcontentloaded' })
    await page.waitForSelector('[data-guide="ads-schedule-calendar"]', { timeout: 30000 })
    await page.locator('.el-calendar__button-group button').last().click()

    await expect(page.locator('.el-calendar__title')).toHaveText(NEXT_LABEL)
    await expect(page.locator('.slot-name').filter({ hasText: '十二月新数据' }).first()).toBeVisible({ timeout: 30000 })
    await page.waitForTimeout(1200)
    // 旧响应若覆盖了新月份，十二月数据会消失、只剩十一月的格子
    await expect(page.locator('.slot-name').filter({ hasText: '十二月新数据' }).first()).toBeVisible()
    expect(await page.locator('.slot-name').filter({ hasText: '十一月旧数据' }).count()).toBe(0)
  })
})
