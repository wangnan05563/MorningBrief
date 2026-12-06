#!/usr/bin/env node
/**
 * T06335 PRD 静态验收脚本（V1.2 评审修订版）
 *
 * 目的：把 PRD 的「结构完整性 + 跨项目复用 + 评审修正」变成可执行门禁。
 * 只做文本结构校验，不评价内容质量。
 *
 * 用法：node scripts/verify-t06335-prd.mjs [文档文件名]
 * 默认校验 V1.2；传入文件名可校验其他版本。
 * 退出码：0 通过；1 失败。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const docName = process.argv[2] || 'product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md';
const docPath = path.join(root, 'docs', docName);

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

// A. 基线结构（V1.0 已有）
check('文档非空且达到完整 PRD 体量', text.length >= 30000, `${text.length} chars`);
check('文档包含 0–10 章 + 附录 + 变更记录', ['## 0.', '## 1.', '## 2.', '## 3.', '## 4.', '## 5.', '## 6.', '## 7.', '## 8.', '## 9.', '## 10.', '## 11.', '## 变更记录'].every(h => text.includes(h)));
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
check('未遗留 TODO/TBD 占位', !/(^|\n)\s*(TODO|TBD)\b|\[TODO\]|\[TBD\]/i.test(text));
check('变更记录含 V1.0、V1.1、V1.2', text.includes('| V1.0 | 2026-11-24 |') && text.includes('| V1.1 | 2026-11-24 |') && text.includes('| V1.2 | 2026-11-24 |'));

// B. 跨项目复用章节
check('标题/版本/关联项目正确', text.includes('V1.2（评审修订稿）') && text.includes('AirMirror 334 / QuietSentry 186 / EmoReply 60'));
check('含第 10 章跨项目复用', text.includes('## 10. 跨项目复用与通用需求沉淀（V1.1 增补）'));
check('含 7 个通用需求族 A–G', ['通用族 A：构建、版本与发布', '通用族 B：Android 生命周期与后台可靠性', '通用族 C：权限、安全与隐私', '通用族 D：设计系统与 UI/UX 治理', '通用族 E：性能、包体与端侧能力', '通用族 F：测试与质量门禁', '通用族 G：文档与项目治理'].every(k => text.includes(k)));
check('含证据基线 580/571/490 与分级 A/B/C/D', ['580', '571', '490', 'A 运行时实测', 'B 构建或静态验证', 'C 方案/文档评估', 'D 未验证/缺环境'].every(k => text.includes(k)));
check('含三项目工作区与主要复用域', ['D:\\code\\otherProjects\\AirMirror', 'D:\\code\\otherProjects\\QuietSentry', 'D:\\code\\otherProjects\\EmoReply'].every(k => text.includes(k)));
check('含复用边界与不复制声明', text.includes('复用判定与边界') && text.includes('不复制三个项目的业务代码') && text.includes('明确不做'));
check('含 18 项增补需求编号', ['FR-ENG-06', 'FR-ENG-07', 'FR-ENG-08', 'FR-ENG-09', 'FR-ENG-10', 'FR-ENG-11', 'FR-ENG-12', 'FR-ENG-13', 'FR-APP-17', 'FR-APP-18', 'FR-APP-19', 'FR-APP-20', 'NFR-PERF-11', 'NFR-PERF-12', 'NFR-SEC-11', 'NFR-SEC-12', 'NFR-UI-01', 'NFR-A11Y-07'].every(k => text.includes(k)));
check('含新增 NFR 与质量门禁 G9–G12', ['NFR-PERF-11', 'NFR-PERF-12', 'NFR-SEC-11', 'NFR-SEC-12', 'NFR-UI-01', 'NFR-A11Y-07', 'G9 合规守卫', 'G10 设计令牌守卫', 'G11 日志卫生守卫', 'G12 文档守卫'].every(k => text.includes(k)));
check('含 3 个新附录 J/K/L', ['附录 J：跨项目已完成任务证据矩阵', '附录 K：跨项目通用需求检查清单', '附录 L：可复用资产路径索引'].every(k => text.includes(k)));
check('含证据矩阵关键任务号', ['T04727', 'T03980', 'T04726', 'T05716', 'T03978', 'T02349', 'T04402', 'T04403', 'T03960', 'T04777', 'T04827', 'T06065', 'T04804', 'T03761'].every(k => text.includes(k)));
check('含勿跨品类复用与风险', text.includes('跨品类误复用') && text.includes('包体阈值冲突') && text.includes('端侧模型成本低估'));
check('无「待补充」类空章节', !/待补充|待完善|暂缺/.test(text));
check('附录 K 检查项不少于 30 条', (text.match(/^- \[ \]/gm) || []).length >= 30, `${(text.match(/^- \[ \]/gm) || []).length} checks`);

// C. V1.2 评审修正回归
check('V1.2 修订：A1 进度接口不误标新增', text.includes('无（响应已含 `updated_at`') && text.includes('`play_progress.updated_at` 已存在'));
check('V1.2 修订：A2 评论敏感词有落点', text.includes('**POST 增加敏感词过滤**') && text.includes('发布前经后端敏感词过滤'));
check('V1.2 修订：A3 资产路径为现行仓库', !text.includes('tools/build.ps1') && !text.includes('scripts/一键发布.bat') && text.includes('scripts/build.ps1'));
check('V1.2 修订：A4 版本状态目录统一', !text.includes('build/patch-sequence.json') && !text.includes('build/patch.txt') && text.includes('.build-state/patch-sequence.json'));
check('V1.2 修订：B1 卡片圆角统一', text.includes('| `radius.card` | 16dp |') && text.includes('卡片 16dp、内嵌 12dp'));
check('V1.2 修订：B2 Token 仅加密存储', text.includes('**EncryptedSharedPreferences 键（Keystore 加密，不进 DataStore）**') && text.includes('从加密存储读取 token'));
check('V1.2 修订：B3 首启三标记 P0', text.includes('| FR-APP-17 | 首启教育页治理 | P0 |') && text.includes('FR-APP-17/18/19/20'));
check('V1.2 修订：B4 7 日留存口径', text.includes('新增设备第 7 日回访口径'));
check('V1.2 修订：B5 编辑残留清理', !text.includes('需登录？见下') && !text.includes('强制回退不可逆？'));
check('V1.2 修订：B6 睡眠 P0/P1 边界', text.includes('P1 增加「本章结束」'));
check('V1.2 修订：B7 P0 接口无 P1 unbind', !text.includes('解绑当前设备（P1；接口见附录 D）') && text.includes('`auth/app/unbind`'));
check('V1.2 修订：B8 包体单位 MiB', text.includes('universal ≤35MiB') && text.includes('arm64 ≤25MiB') && text.includes('G5 包体 | universal ≤ 35MiB'));
check('V1.2 修订：C1 dataSync 限制', text.includes('Service.onTimeout') && text.includes('不直接启动 `dataSync` 型 FGS'));
check('V1.2 修订：C2 Android 字体栈', !text.includes('PingFang SC') && !text.includes('font-feature-settings'));
check('V1.2 修订：C3 debug 包名', text.includes('AllowDebugSuffix') && text.includes('debug 允许 `.debug` 后缀'));
check('V1.2 修订：C4 crash-free 数据源', text.includes('指标数据源：crash-free/ANR 由 `POST /api/v1/client/report`'));
check('V1.2 修订：C5 令牌 TTL/限流', text.includes('默认 access 2h、refresh 30d') && text.includes('单设备 ≤5 次/10 分钟'));
check('V1.2 修订：C6 人日重估', text.includes('V1.1 增补增量') && text.includes('约 7–9 周'));
check('V1.2 修订：C7 原型日期星期', text.includes('11 月 24 日 · 周二') && text.includes('11月24日 周二'));
check('V1.2 修订：C8 Android 8 验收载体', text.includes('Android 8 兼容项可用模拟器') && text.includes('性能/后台/耗电必须真机'));

console.log(`Document: ${docPath}`);
console.log(`Length: ${text.length} chars, ${lines.length} lines`);
for (const p of passes) console.log(p);
for (const f of failures) console.error(f);

if (failures.length > 0) {
  console.error(`\nRESULT: FAIL (${failures.length} checks failed)`);
  process.exit(1);
}
console.log(`\nRESULT: PASS (${passes.length} checks)`);
