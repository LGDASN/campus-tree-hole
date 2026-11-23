// 注册表单校验（接口文档 3.1.1）：注册 = 手机号 + 密码 + 学校 + 勾选公约
// 抽出为纯函数以便单测；页面提交前直接复用它。
//
// ⚠️ 这两个正则必须与后端 `RegisterRequest` 的注解**保持一致** ——
//    前端校验只影响体验，绕过它不该有任何后果；两侧不一致的后果是
//    "前端拦住了后端能过的值"或"前端放过后端才报 10001"，联调时会被当成 bug。
//
//    - 手机号：后端 `^1[3-9]\d{9}$`。（旧前端写成 `^1\d{10}$`，`12x` 号段能过前端再被后端拒）
//    - 密码：文档 3.1.1 只要求"8-20 位，须同时包含字母与数字"，**没有禁止符号**；
//      后端用的是 `\S{8,20}`（允许 `!@#` 等符号）。（旧前端写成 `[A-Za-z\d]{8,20}`，
//      会把 `abc12345!` 拦在提交前，而后端其实是收的）

/** 手机号：11 位中国大陆号码（与后端 `^1[3-9]\d{9}$` 逐字一致） */
export const phonePattern = /^1[3-9]\d{9}$/

/** 密码：8-20 位、须同时含字母与数字（与后端 `^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$` 逐字一致） */
export const passwordPattern = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/

export function validateRegisterForm({ phone, password, schoolId, agreed }) {
  const errors = {}
  if (!phonePattern.test(phone || '')) {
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
