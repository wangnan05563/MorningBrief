/**
 * M11：危险确认中的 Release 链接必须是结构化安全链接，升级轮询必须退避并停止。
 * 运行：cd apps/admin-web && node --test tests/unit/about-danger-links.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import { buildDangerText, safeLinkHref } from '../../src/utils/dangerConfirmText.js'

const ABOUT = readFileSync(
  new URL('../../src/views/about/About.vue', import.meta.url),
  'utf8',
)

describe('M11 Release 链接', () => {
  it('结构化链接渲染为可点击 a，而不是被转义的 HTML 源码', () => {
    const html = buildDangerText({
      action: '立即更新',
      target: '1.0.0 → 1.0.1',
      links: [
        { label: '更新包来源：', text: 'Release 页面', url: 'https://github.com/acme/repo/releases/tag/v1.0.1' },
      ],
    })
    assert.match(html, /更新包来源：<a href="https:\/\/github\.com\/acme\/repo\/releases\/tag\/v1\.0\.1"/)
    assert.match(html, />Release 页面<\/a>/)
    assert.match(html, /target="_blank" rel="noopener noreferrer"/)
  })

  it('只允许 http/https，javascript: 伪协议被丢弃', () => {
    assert.equal(safeLinkHref('javascript:alert(1)'), null)
    assert.equal(safeLinkHref('data:text/html,<script>alert(1)</script>'), null)
    assert.equal(safeLinkHref('https://example.com/a?b=1'), 'https://example.com/a?b=1')
    const html = buildDangerText({
      action: 'x',
      target: 'y',
      links: [{ text: 'bad', url: 'javascript:alert(1)' }],
    })
    assert.doesNotMatch(html, /javascript:/)
  })

  it('About 不再拼 HTML 字符串，改用 links 字段', () => {
    assert.match(ABOUT, /links: st\.url\s*\? \[\{ label: '更新包来源：', text: 'Release 页面', url: st\.url \}\]/)
    assert.doesNotMatch(ABOUT, /<a href="\$\{st\.url\}"/)
  })
})

describe('M11 升级轮询退避', () => {
  it('连续失败按指数退避，达到上限后停止自动刷新并提供手动入口', () => {
    assert.match(ABOUT, /UPGRADE_POLL_BASE_MS = 2000/)
    assert.match(ABOUT, /UPGRADE_POLL_MAX_MS = 30000/)
    assert.match(ABOUT, /UPGRADE_POLL_MAX_FAILURES = 8/)
    assert.match(ABOUT, /UPGRADE_POLL_BASE_MS \* 2 \*\* \(pollFailures - 1\)/)
    assert.match(ABOUT, /pollFailures >= UPGRADE_POLL_MAX_FAILURES/)
    assert.match(ABOUT, /已暂停自动刷新/)
    assert.match(ABOUT, /label="刷新升级状态"/)
    assert.match(ABOUT, /function retryUpgradeStatus\(\)/)
  })

  it('成功轮询清零失败计数，终态不再安排下一次轮询', () => {
    assert.match(ABOUT, /一次成功即清零失败计数/)
    assert.match(ABOUT, /pollFailures = 0/)
    assert.match(ABOUT, /const terminal = \['restarting', 'dev_staged', 'error'\]/)
  })
})
