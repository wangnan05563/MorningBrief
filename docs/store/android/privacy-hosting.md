# 公网隐私政策 URL 托管清单

状态：**已完成（2026-12-13）**
公网 URL：<https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/legal/android-privacy.html>

落地方式：对象存储（COS）公开读 + `text/html; charset=utf-8`，由 `apps/android/scripts/android/render_privacy.py` 从唯一源 `docs/legal/android-privacy.md` 渲染，输出 `docs/legal/android-privacy.html` 后上传到 COS key `legal/android-privacy.html`。无鉴权、无跳转、HTTP 200。

## 一、唯一内容源

| 项 | 值 |
|---|---|
| 源文件 | `docs/legal/android-privacy.md` |
| 应用内同一正文 | `apps/android/app/src/main/assets/legal/privacy_policy.md` |
| 字节数 | 3,840 |
| SHA-256 | `E14B881984B8B768453989A814494095C9F98D479416205AC8F9DA26C2EEF877` |
| 生效日期 | 2026-11-26 |

两份文件 SHA-256 相同，商店页面必须与该正文一致；任何改动都要同步改两份并更新本清单日期/哈希。

## 二、可接受的托管方式（任选其一）

### A. GitHub Pages（仓库公开时）

1. 将 `docs/legal/android-privacy.md` 推到公开仓库 `main`。
2. 在仓库 Settings → Pages 选择分支目录，或加一个 `docs/privacy/index.html`。
3. 生成 `https://<owner>.github.io/<repo>/...` 的 HTTPS 地址。
4. 用无痕窗口打开，确认不登录可见、无 404、正文完整。

> 当前远端 `wangnan05563/MorningBrief` 的 `docs/legal/` 只有小程序隐私政策与用户协议，没有 `android-privacy.md`；因此现有 GitHub URL 不能作为本应用隐私 URL。

### B. 对象存储 / CDN（推荐正式产品）

1. 把 Markdown 渲染为静态 HTML（保留标题层级与日期）。
2. 上传到公开读的对象存储（COS/OSS/S3/R2），设置 `Content-Type: text/html; charset=utf-8`。
3. 绑定 HTTPS 域名，例如 `https://privacy.morningbrief.app/android`。
4. 配置 200 状态、无鉴权、无 `X-Frame-Options: DENY` 影响商店抓取。

### C. 后端静态路由

在已部署的 HTTPS 后端增加 `/legal/android-privacy` 静态页；必须与 App 内正文同源生成，避免两套文案。

## 三、验收命令

```bash
curl -I https://<最终 URL>
curl -s https://<最终 URL> | sha256sum
```

要求：HTTP 200、证书有效、无跳转到登录页；正文渲染后与源文件语义一致。若托管的是 HTML，哈希不会与 Markdown 相同，应保存渲染前的 Markdown 副本并记录其 SHA-256。

## 四、登记位置

- Google Play Console → 应用内容 → 隐私政策，填入最终 URL。
- 国内各商店：隐私政策链接、权限说明、数据安全表分别填写同一 URL。
- 应用内「我的 → 隐私」仍保留本地正文，不依赖公网可用性。

## 五、完成后回填

- [x] 公网 URL：`https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/legal/android-privacy.html`
- [ ] 无痕访问截图：待商店提交时补
- [ ] 商店后台登记截图：待商店后台登记（T08633 一并处理）
- [x] 登记日期/操作人：2026-12-13，Agent（发布材料整理）

## 六、本次验收记录（2026-12-13）

- Markdown 源 SHA-256：`e14b881984b8b768453989a814494095c9f98d479416205ac8f9da26c2eef877`（与第 13 行历史值一致，正文未漂移）。
- 渲染 HTML SHA-256：`42eaae4b9d8ce98801a03b0234b1796284b9d3672b2dcf06a4a3c16deae5ad13`。
- 公网 `GET`：HTTP 200，`Content-Type: text/html; charset=utf-8`，5,584 字节，标题「MorningBrief Android 隐私政策」，正文关键段落存在。
- 复现：`python apps/android/scripts/android/render_privacy.py`，再用 `cos_publish.py` 或 COS SDK 上传同 key。
