/**
 * T06370：小程序「绑定安卓 App」页面与入口静态/行为测试。
 * 运行：node --test apps/miniprogram/tests/device-bind.test.js
 */
const { test, describe } = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const ROOT = path.join(__dirname, '..');

function loadPage(confirmImpl) {
  const calls = [];
  const toasts = [];
  let definition = null;
  const sandbox = {
    require(id) {
      if (id === '../../services/api') {
        return {
          confirmAppPair: async (code) => {
            calls.push(code);
            return confirmImpl(code);
          },
        };
      }
      return require(id);
    },
    Page(def) { definition = def; },
    wx: { showToast: (o) => toasts.push(o) },
    console,
  };
  vm.runInNewContext(fs.readFileSync(path.join(ROOT, 'pages/device-bind/device-bind.js'), 'utf8'), sandbox);
  const page = {
    data: { ...definition.data },
    setData(patch) { Object.assign(this.data, patch); },
  };
  for (const key of Object.keys(definition)) {
    if (typeof definition[key] === 'function') page[key] = definition[key].bind(page);
  }
  return { page, calls, toasts };
}

describe('T06370 device-bind page', () => {
  test('输入只保留最多 6 位数字', () => {
    const { page } = loadPage(async () => ({ bound: true }));
    page.onInput({ detail: { value: '12a34b567' } });
    assert.strictEqual(page.data.code, '123456');
  });

  test('不足 6 位不提交并提示', async () => {
    const { page, calls, toasts } = loadPage(async () => ({ bound: true }));
    page.onInput({ detail: { value: '123' } });
    await page.onConfirm();
    assert.deepStrictEqual(calls, []);
    assert.strictEqual(page.data.errorMessage, '请输入 6 位数字配对码');
    assert.strictEqual(toasts.length, 1);
  });

  test('6 位码确认成功展示绑定成功并清除 submitting', async () => {
    const { page, calls } = loadPage(async (code) => ({ bound: true, code }));
    page.onInput({ detail: { value: '261218' } });
    const result = await page.onConfirm();
    assert.deepStrictEqual(calls, ['261218']);
    assert.strictEqual(result.bound, true);
    assert.strictEqual(page.data.submitting, false);
    assert.ok(page.data.successMessage.includes('绑定成功'));
    assert.strictEqual(page.data.errorMessage, '');
  });

  test('服务端拒绝时展示服务端文案并允许重试', async () => {
    const { page } = loadPage(async () => { throw new Error('配对码已过期，请在 App 刷新'); });
    page.onInput({ detail: { value: '261218' } });
    const result = await page.onConfirm();
    assert.strictEqual(result, null);
    assert.strictEqual(page.data.submitting, false);
    assert.strictEqual(page.data.errorMessage, '配对码已过期，请在 App 刷新');
  });

  test('app.json / profile 入口 / api.js 已接入', () => {
    const appJson = JSON.parse(fs.readFileSync(path.join(ROOT, 'app.json'), 'utf8'));
    assert.ok(appJson.pages.includes('pages/device-bind/device-bind'));
    const wxml = fs.readFileSync(path.join(ROOT, 'pages/profile/profile.wxml'), 'utf8');
    assert.ok(wxml.includes('data-key="deviceBind"'));
    const profileJs = fs.readFileSync(path.join(ROOT, 'pages/profile/profile.js'), 'utf8');
    assert.ok(profileJs.includes("deviceBind: '/pages/device-bind/device-bind'"));
    const apiJs = fs.readFileSync(path.join(ROOT, 'services/api.js'), 'utf8');
    assert.ok(apiJs.includes("url: '/auth/app/pair/confirm'"));
    assert.ok(apiJs.includes('confirmAppPair,'));
  });
});