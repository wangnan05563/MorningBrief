/**
 * 低优先级第 22 条：E2E 静态服务的路径越界、方法白名单与构建输入。
 */
import assert from 'node:assert/strict'
import path from 'node:path'
import { describe, it } from 'node:test'

import {
  BUILD_INPUTS,
  isStaticMethodAllowed,
  safeStaticPath,
} from '../../scripts/e2e-static-lib.mjs'

const DIST = path.resolve('dist-e2e-fixture')

describe('safeStaticPath', () => {
  it('映射 /news 前缀到 dist，并允许合法资源', () => {
    assert.equal(safeStaticPath('/news/assets/app.js', DIST), path.join(DIST, 'assets', 'app.js'))
    assert.equal(safeStaticPath('/news', DIST), DIST)
  })

  it('拒绝 ../ 和编码后的越界路径', () => {
    assert.equal(safeStaticPath('/../secret.txt', DIST), null)
    assert.equal(safeStaticPath('/%2e%2e/secret.txt', DIST), null)
    assert.equal(safeStaticPath('/assets/%2e%2e/%2e%2e/secret.txt', DIST), null)
  })

  it('不误杀 dist 内以 .. 开头的合法文件名', () => {
    assert.equal(safeStaticPath('/news/..well-known', DIST), path.join(DIST, '..well-known'))
  })
})

describe('静态方法白名单', () => {
  it('只放行 GET/HEAD', () => {
    assert.equal(isStaticMethodAllowed('GET'), true)
    assert.equal(isStaticMethodAllowed('HEAD'), true)
    for (const method of ['POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']) {
      assert.equal(isStaticMethodAllowed(method), false, method)
    }
  })
})

describe('构建输入', () => {
  it('锁文件与 build 前置 lint 配置变化都会触发重建', () => {
    for (const name of ['package-lock.json', 'eslint.config.js', 'vite.config.js']) {
      assert.ok(BUILD_INPUTS.includes(name), `${name} 不在 BUILD_INPUTS`)
    }
  })
})
