/**
 * M6 自助改密长度口径：字符数与 bcrypt 的 72 字节截断边界。
 *
 * 只限「64 个字符」时，64 个汉字是 192 字节；bcrypt 只取前 72 字节，
 * 前 24 个汉字相同的两个口令会得到同一哈希。这里同时守常量计算和页面接线。
 * 运行：cd apps/admin-web && node --test tests/unit/password-policy.test.mjs
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'

import {
  MAX_ADMIN_PASSWORD_BYTES,
  MAX_ADMIN_PASSWORD_LEN,
  exceedsPasswordByteLimit,
  utf8ByteLength,
} from '../../src/constants/password.js'

const LAYOUT = readFileSync(
  new URL('../../src/layouts/Layout.vue', import.meta.url),
  'utf8',
)
const ADMIN_USERS = readFileSync(
  new URL('../../src/views/system/AdminUsers.vue', import.meta.url),
  'utf8',
)

describe('M6 密码字节口径', () => {
  it('UTF-8 字节数按真实编码计算（ASCII / 汉字 / emoji）', () => {
    assert.equal(utf8ByteLength('a'.repeat(72)), 72)
    assert.equal(utf8ByteLength('汉'.repeat(24)), 72)
    assert.equal(utf8ByteLength('😀'.repeat(18)), 72)
  })

  it('72 字节是允许边界，超出即拒绝', () => {
    assert.equal(exceedsPasswordByteLimit('a'.repeat(72)), false)
    assert.equal(exceedsPasswordByteLimit('a'.repeat(73)), true)
    assert.equal(exceedsPasswordByteLimit('汉'.repeat(24)), false)
    assert.equal(exceedsPasswordByteLimit('汉'.repeat(25)), true)
    assert.equal(MAX_ADMIN_PASSWORD_BYTES, 72)
    assert.equal(MAX_ADMIN_PASSWORD_LEN, 64)
  })

  it('Layout 改密表单有字符上限、字节校验和输入长度限制', () => {
    assert.match(LAYOUT, /maxlength="MAX_ADMIN_PASSWORD_LEN"/)
    assert.match(LAYOUT, /max:\s*MAX_ADMIN_PASSWORD_LEN/)
    assert.match(LAYOUT, /exceedsPasswordByteLimit\(value\)/)
    assert.match(LAYOUT, /passwordByteLimitMessage\('新密码'\)/)
  })

  it('后台账号新建/重置口令同样走字节校验', () => {
    assert.equal(
      (ADMIN_USERS.match(/exceedsPasswordByteLimit\(value\)/g) || []).length,
      2,
      '新建与重置两处规则都要有字节校验，少一处就会把 400 留到后端',
    )
    assert.equal(
      (ADMIN_USERS.match(/passwordByteLimitMessage\('口令'\)/g) || []).length,
      2,
    )
    assert.match(ADMIN_USERS, /≤\$\{MAX_ADMIN_PASSWORD_BYTES\} 字节/)
  })
})
