// 注册表单校验（接口文档 3.1.1）：注册 = 手机号 + 密码 + 学校 + 勾选公约
// 抽出为纯函数以便单测；页面提交前直接复用它

export const passwordPattern = /^(?=.*[A-Za-z])(?=.*\d)[A-Za-z\d]{8,20}$/

export function validateRegisterForm({ phone, password, schoolId, agreed }) {
  const errors = {}
  if (!/^1\d{10}$/.test(phone || '')) {
    errors.phone = '请输入 11 位手机号'
  }
  if (!passwordPattern.test(password || '')) {
    errors.password = '密码须为 8-20 位，且同时包含字母和数字'
  }
  if (!schoolId) {
    errors.schoolId = '请选择学校'
  }
  if (!agreed) {
    errors.agreed = '请先阅读并同意《社区公约》与《隐私政策》'
  }
  return errors
}
