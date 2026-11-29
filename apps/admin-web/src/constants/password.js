/**
 * 改密最小长度：与后端 backend/app/core/security.py 的 MIN_ADMIN_PASSWORD_LEN
 * 是同一口径（《详细设计说明书》change-password minLength 8）。
 * help-fact-claims 门禁会比对「后端常量 / 本文件 / 帮助页正文」三者，改一处必须三处一起改。
 */
export const MIN_ADMIN_PASSWORD_LEN = 8

// 字符数上限：与后端 MAX_ADMIN_PASSWORD_LEN 同口径。
export const MAX_ADMIN_PASSWORD_LEN = 64

// bcrypt 只处理前 72 字节，超出部分会被静默截断。64 个汉字是 192 字节，
// 只限「64 个字符」会让两个前 24 个汉字相同的口令得到同一哈希。
export const MAX_ADMIN_PASSWORD_BYTES = 72

export function utf8ByteLength(value) {
  const text = String(value || '')
  let bytes = 0
  for (const char of text) {
    const code = char.codePointAt(0)
    if (code <= 0x7f) bytes += 1
    else if (code <= 0x7ff) bytes += 2
    else if (code <= 0xffff) bytes += 3
    else bytes += 4
  }
  return bytes
}

export function exceedsPasswordByteLimit(value) {
  return utf8ByteLength(value) > MAX_ADMIN_PASSWORD_BYTES
}

export function passwordByteLimitMessage(label = '密码') {
  return `${label}不能超过 ${MAX_ADMIN_PASSWORD_BYTES} 字节（约 ${
    MAX_ADMIN_PASSWORD_BYTES
  } 个英文字符或 24 个汉字）`
}
