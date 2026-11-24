#!/usr/bin/env node
/**
 * T06335 PRD 静态验收脚本
 *
 * 目的：把 PRD 的「结构完整性」变成可执行门禁，避免文档漏章节、漏关键约束或误带
 * 开发环境敏感域名。只做文本结构校验，不评价内容质量。
 *
 * 用法：node scripts/verify-t06335-prd.mjs
 * 退出码：0 通过；1 失败。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const docPath = path.join(root, 'docs', 'MorningBrief-安卓App-PRD-v1.0-20261124.md');

const failures = [];
const passes = [];

function check(name, condition, detail = '') {
  if (condition) {
    passes.push(`PASS ${name}${detail ? ` (${detail})` : ''}`);
  } else {
    failures.push(`FAIL ${name}${detail ? ` (${detail})` : ''}`);
  }
}

if (!fs.existsSync(docPath)) {
  console.error(`FAIL 文档不存在: ${docPath}`);
  process.exit(1);
}

const text = fs.readFileSync(docPath, 'utf8');
const lines = text.split(/\r?\n/);

check('文档非空且达到完整 PRD 体量', text.length >= 30000, `${text.length} chars`);
check('文档包含 10 个一级章节 + 摘要/变更记录', ['## 0.', '## 1.', '## 2.', '## 3.', '## 4.', '## 5.', '## 6.', '## 7.', '## 8.', '## 9.', '## 10.', '## 变更记录'].every(h => text.includes(h)));
check('包含产品概述（背景/定位/用户/目标/范围）', ['背景', '产品定位与核心价值', '目标用户与典型场景', '产品目标与成功指标', '范围界定'].every(k => text.includes(k)));
check('包含用户角色与权限矩阵', text.includes('用户角色与权限') && text.includes('权限矩阵'));
check('包含基础/扩展/App 专属三类功能需求', text.includes('基础功能（源自小程序）') && text.includes('扩展功能（源自竞品调研）') && text.includes('专属 App 功能'));
check('包含 P0/P1/P2 优先级定义', text.includes('P0（必须）') && text.includes('P1（建议）') && text.includes('P2（可选）'));
check('包含非功能需求（性能/安全/兼容/无障碍）', ['性能与容量', '安全与隐私', '兼容性', '无障碍', '可观测性'].every(k => text.includes(k)));
check('包含技术架构与模块划分', text.includes('总体架构') && text.includes('模块划分') && text.includes('Media3'));
check('包含播放器/下载/同步关键设计', ['播放器设计', '下载管理', '进度同步与冲突'].every(k => text.includes(k)));
check('包含后端接口复用与新增清单', text.includes('复用的现有接口') && text.includes('新增接口（P0）') && text.includes('/api/v1/app/config') && text.includes('/api/v1/auth/app/pair/create'));
check('包含 AirMirror 工程化复用与脚本契约', text.includes('与 AirMirror 的复用接口定义') && text.includes('scripts/android/build.ps1') && text.includes('versionPatch'));
check('包含一键发布与回滚逻辑', text.includes('`release.ps1` 逻辑') && text.includes('失败回滚') && text.includes('aapt dump badging') && text.includes('apksigner'));
check('包含 UI/UX 设计令牌与核心页面原型', ['设计令牌', '导航结构', '核心页面原型与规格'].every(k => text.includes(k)));
check('包含 18 个小程序页面映射', text.includes('页面级功能清单') && text.includes('小程序 18 页 → App 承载映射'));
check('包含 5 个 GitHub 竞品项目', ['AntennaPod', 'Podcini', 'Audiobookshelf', 'Voice', 'Tsacdop'].every(k => text.includes(k)));
check('包含验收标准与测试矩阵', text.includes('P0 验收表') && text.includes('测试矩阵') && text.includes('发布门槛'));
check('包含参考链接不少于 10 条', (text.match(/https:\/\//g) || []).length >= 10, `${(text.match(/https:\/\//g) || []).length} links`);
check('未夹带开发隧道敏感域名', !/tailbca47|ts\.net|tailscale/i.test(text));
check('未遗留 TODO/TBD 占位', !/\bTODO\b|\bTBD\b/i.test(text));
check('变更记录含 V1.0', text.includes('| V1.0 | 2026-11-24 |'));

console.log(`Document: ${docPath}`);
console.log(`Length: ${text.length} chars, ${lines.length} lines`);
for (const p of passes) console.log(p);
for (const f of failures) console.error(f);

if (failures.length > 0) {
  console.error(`\nRESULT: FAIL (${failures.length} checks failed)`);
  process.exit(1);
}
console.log(`\nRESULT: PASS (${passes.length} checks)`);
