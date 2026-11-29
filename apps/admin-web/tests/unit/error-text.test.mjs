/**
 * 低优先级第 15 条：用户可见错误必须统一走后端中文 / 场景兜底，
 * 不能把 Axios 传输层英文原文甩给值班。
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import { errorText } from '../../src/utils/errorText.js'

const read = (rel) => readFileSync(new URL(rel, import.meta.url), 'utf8').replace(/\r\n/g, '\n')

describe('errorText 取值优先级', () => {
  it('后端信封 message 优先，payload 次之，响应 detail 兜底', () => {
    assert.equal(
      errorText({ payload: { message: 'payload 文案' }, response: { data: { message: 'body 文案' } } }, '兜底'),
      'payload 文案',
    )
    assert.equal(errorText({ response: { data: { message: '参数不合法' } } }, '兜底'), '参数不合法')
    assert.equal(errorText({ response: { data: { detail: 'FastAPI detail' } } }, '兜底'), 'FastAPI detail')
  })

  it('Axios 传输层噪声一律换成场景化中文兜底', () => {
    for (const raw of [
      'Request failed with status code 500',
      'Network Error',
      'Failed to fetch',
      'Load failed',
      'timeout of 60000ms exceeded',
    ]) {
      assert.equal(errorText(new Error(raw), '统计概览加载失败'), '统计概览加载失败', raw)
    }
  })

  it('真实异常文案保留，空错误也给出兜底', () => {
    assert.equal(errorText(new Error('数据库文件被占用'), '保存失败'), '数据库文件被占用')
    assert.equal(errorText(null, '保存失败'), '保存失败')
    assert.equal(errorText({}, ''), '')
  })
})

describe('页面接线守卫', () => {
  const pages = [
    'src/views/queue/QueueManagement.vue',
    'src/views/review/ReviewList.vue',
    'src/views/system/AdminUsers.vue',
    'src/views/ai/KnowledgeQA.vue',
    'src/views/maintenance/DatabaseAdmin.vue',
    'src/views/stats/RssHealth.vue',
    'src/views/stats/StatsOverview.vue',
    'src/components/AuditTrail.vue',
  ]

  it('指定页面都引用统一工具，不再各自实现/直接透出 e.message', () => {
    for (const rel of pages) {
      const source = read(`../../${rel}`)
      assert.match(source, /import \{ errorText \} from '.*utils\/errorText'/, `${rel} 未接入 errorText`)
      assert.doesNotMatch(
        source,
        /(?:listError|detailError|error|modelError|channelOptionsError|overviewError|trendError)\.value\s*=\s*e\?\.message/,
        `${rel} 仍直接透出 e.message`,
      )
      assert.doesNotMatch(source, /function (?:errorText|loadErrorText)\(/, `${rel} 仍保留局部错误文案实现`)
    }
  })

  it('notifyErrorOnce 的默认文案也走统一工具', () => {
    const message = read('../../src/utils/message.js')
    assert.match(message, /text \|\| errorText\(err\)/)
    assert.doesNotMatch(message, /text \|\| err\?\.message/)
  })
})
