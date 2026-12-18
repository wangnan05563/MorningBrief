/**
 * T06370：绑定安卓 App —— 输入 App 上显示的 6 位配对码并确认。
 * 确认成功后 App 轮询拿到当前微信账号的 token，并在 3 秒内完成收藏/进度合并。
 */
const { confirmAppPair } = require('../../services/api');

Page({
  data: {
    code: '',
    submitting: false,
    errorMessage: '',
    successMessage: '',
  },

  onInput(e) {
    const code = String((e && e.detail && e.detail.value) || '').replace(/\D/g, '').slice(0, 6);
    this.setData({ code, errorMessage: '', successMessage: '' });
    return code;
  },

  async onConfirm() {
    if (this.data.submitting) return null;
    const code = String(this.data.code || '').trim();
    if (!/^\d{6}$/.test(code)) {
      const message = '请输入 6 位数字配对码';
      this.setData({ errorMessage: message, successMessage: '' });
      wx.showToast({ title: message, icon: 'none' });
      return null;
    }
    this.setData({ submitting: true, errorMessage: '', successMessage: '' });
    try {
      const result = await confirmAppPair(code);
      const message = '绑定成功，请返回安卓 App 查看同步结果';
      this.setData({ submitting: false, successMessage: message });
      wx.showToast({ title: '绑定成功', icon: 'success' });
      return result;
    } catch (err) {
      const message = (err && err.message) || '绑定失败，请稍后重试';
      this.setData({ submitting: false, errorMessage: message });
      wx.showToast({ title: message, icon: 'none' });
      return null;
    }
  },
});