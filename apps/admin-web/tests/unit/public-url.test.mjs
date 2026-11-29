/**
 * 低优先级第 17 条：公网地址与路径前缀拼接不能手工字符串相加。
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import { joinPublicUrl } from '../../src/utils/publicUrl.js'

describe('joinPublicUrl', () => {
  it('base 无尾斜杠、prefix 有/无前导斜杠都只产生一个分隔符', () => {
    assert.equal(joinPublicUrl('https://demo.example.com', '/news'), 'https://demo.example.com/news')
    assert.equal(joinPublicUrl('https://demo.example.com/', 'news'), 'https://demo.example.com/news')
    assert.equal(joinPublicUrl('https://demo.example.com//', '//news'), 'https://demo.example.com/news')
  })

  it('base 自带路径时保留，不被 prefix 覆盖', () => {
    assert.equal(joinPublicUrl('https://demo.example.com/tunnel', '/news'), 'https://demo.example.com/tunnel/news')
    assert.equal(joinPublicUrl('https://demo.example.com/tunnel/', '/news/'), 'https://demo.example.com/tunnel/news/')
  })

  it('空 base / 非法 base 返回空串，由调用方拦住打开', () => {
    assert.equal(joinPublicUrl('', '/news'), '')
    assert.equal(joinPublicUrl('demo.example.com', '/news'), '')
    assert.equal(joinPublicUrl(null), '')
  })

  it('Tunnel 不再用字符串相加拼公网入口', () => {
    const source = readFileSync(new URL('../../src/views/tunnel/Tunnel.vue', import.meta.url), 'utf8')
    assert.match(source, /joinPublicUrl\(status\.public_url, status\.path_prefix\)/)
    assert.doesNotMatch(source, /status\.public_url \+ \(status\.path_prefix/)
  })
})
