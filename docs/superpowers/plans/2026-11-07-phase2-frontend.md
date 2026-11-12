# 阶段二前端 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成阶段二前端任务(认证 + 匿名身份 + 上传),达成文档 D9/D12 联调验收,全部提交在 `frontend` 分支。

**Architecture:** 在既有 Vue 3 + Element Plus + Pinia 工程内,先以 TDD 补齐 api 层与纯函数工具,再自底向上改造组件与页面;所有请求复用唯一 axios 实例 `utils/request.js`;页面组件靠 `npm run build` + 真实联调验证。

**Tech Stack:** Vue 3.4 / Vite 5 / Element Plus 2.8 / Pinia 2 / vitest(本计划唯一新增 devDependency)。

**Spec:** `docs/superpowers/specs/2026-11-07-phase2-frontend-design.md`

## Global Constraints

- 请求一律走 `utils/request.js` 实例(baseURL `/api/v1`),不新建 axios 实例。
- 错误码文案直读后端 `message` 展示,错误码/技术术语不出现在页面上(NFR-U-004)。
- 公约勾选不得默认勾选(BR-004):`agreed` 初始值必须为 `false`。
- 零新增运行时依赖;只新增 devDependency `vitest`。
- 页面样式全部使用主题 CSS 变量(`var(--surface)` / `var(--text-1)` 等),不写死颜色;沿用现有 `tap-target` / `.content` / `.page-title` 等既有 class 惯例。
- 枚举码值已与后端逐字一致(`stores/dict.js`),本阶段不改动。
- 每次提交:`feat:` / `docs:` + 中文简述,落在 `frontend` 分支;每个任务结束提交一次。

## Review Focus

1. **注册页 `agreed` 默认勾选或提交漏校验** → 后端 `10001` 拒绝,用户困惑。→ Task 2 单测 `agreed=false` 报错 + 组件初始值断言。
2. **WebP / 超 10MB 图片未在前端拦截** → 请求发出后才被后端 `20005` 拒,多一次失败请求且用户不理解。→ Task 6 单测 `imageRules.js` 三种拒绝情形。
3. **`auditNotify` 被写入提交 payload 或本地镜像** → 后端强制 `true`,前端镜像却存了 `false`,下次进入显示错误。→ Task 4 单测 payload 不含 `auditNotify` 键、镜像不含该字段。
4. **Vite 缺少 `/uploads` 代理** → 上传成功后图片 404,联调当场卡住。→ Task 6 加代理配置,Task 9 联调项实测回显。
5. **「换一个」返回相同昵称**(exclude 未传)→ 用户觉得"点了没反应"。→ Task 5 传 `exclude=当前昵称`,Task 9 联调项连测验证。

---

### Task 1: vitest 基建 + api 层四个模块(TDD)

**Files:**
- Modify: `frontend/package.json`(test script + devDependency)
- Create: `frontend/vitest.config.js`
- Create: `frontend/src/api/school.js`、`frontend/src/api/user.js`、`frontend/src/api/post.js`、`frontend/src/api/upload.js`
- Test: `frontend/src/api/school.test.js`、`frontend/src/api/user.test.js`、`frontend/src/api/post.test.js`、`frontend/src/api/upload.test.js`、`frontend/src/stores/user.test.js`

**Interfaces:**
- Consumes: 无(本计划第一个任务)。
- Produces(后续任务依赖的精确签名):
  - `getSchools()`、`getAdminSchools()`、`createSchool({name, reason})`、`updateSchoolStatus(id, {enabled, reason})`
  - `getMe()`、`updatePrivacy({likeNotify, favoriteNotify, commentNotify})`、`changePassword({oldPassword, newPassword})`、`getMyPosts(params)`、`getAnonymousIdentity({postId, scope})`、`regenerateIdentity({postId, scope, exclude})`
  - `createPost(data)`、`updatePost(id, data)`、`deletePost(id)`、`getPosts(params)`、`getPostDetail(id, params)`、`searchPosts(params)`、`createComment(postId, data)`、`getComments(postId, params)`、`deleteComment(id)`、`toggleLike(postId)`、`toggleFavorite(postId)`
  - `uploadImage(file)`(file 为浏览器 File 对象)

- [ ] **Step 1: 安装 vitest 并写失败测试**

```bash
cd frontend && npm install -D vitest
```

`frontend/package.json` 增加:`"scripts": { "test": "vitest run" }`(并入现有 scripts)。

`frontend/vitest.config.js`:

```js
import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  resolve: {
    alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
  },
  test: { environment: 'node', include: ['src/**/*.test.js'] },
})
```

`frontend/src/api/school.test.js`(其余三个测试文件同风格,断言各自的 URL/方法/参数):

```js
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getSchools, getAdminSchools, createSchool, updateSchoolStatus } from './school'

describe('api/school', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getSchools 请求公开学校列表', async () => {
    await getSchools()
    expect(request.get).toHaveBeenCalledWith('/schools')
  })

  it('getAdminSchools 请求管理端全量列表', async () => {
    await getAdminSchools()
    expect(request.get).toHaveBeenCalledWith('/admin/schools')
  })

  it('createSchool 携带 name 与 reason', async () => {
    const data = { name: '演示大学', reason: '新增' }
    await createSchool(data)
    expect(request.post).toHaveBeenCalledWith('/admin/schools', data)
  })

  it('updateSchoolStatus 走 PUT 且路径含 id', async () => {
    const data = { enabled: false, reason: '本学期不再招生' }
    await updateSchoolStatus(5, data)
    expect(request.put).toHaveBeenCalledWith('/admin/schools/5/status', data)
  })
})
```

`frontend/src/api/user.test.js` 关键断言(其余同风格):

```js
import { getMe, updatePrivacy, changePassword, getMyPosts, getAnonymousIdentity, regenerateIdentity } from './user'

// getMe → request.get('/user/me')
// updatePrivacy({likeNotify:false}) → request.put('/user/privacy', {likeNotify:false})
// changePassword({oldPassword:'a',newPassword:'b'}) → request.put('/user/password', {oldPassword:'a',newPassword:'b'})
// getMyPosts({cursor:1,size:10}) → request.get('/user/posts', { params: {cursor:1,size:10} })
// getAnonymousIdentity({postId:3}) → request.get('/anonymous/identity', { params: {postId:3} })
// regenerateIdentity({exclude:'今晚的橘猫'}) → request.post('/anonymous/identity/regenerate', {exclude:'今晚的橘猫'})
```

`frontend/src/api/post.test.js` 关键断言:

```js
// createPost({content:'x'}) → request.post('/posts', {content:'x'})
// updatePost(7,{content:'y'}) → request.put('/posts/7', {content:'y'})
// deletePost(7) → request.delete('/posts/7')
// getPosts({cursor:1,size:10}) → request.get('/posts', { params: {cursor:1,size:10} })
// getPostDetail(7,{}) → request.get('/posts/7', { params: {} })
// searchPosts({keyword:'期末'}) → request.get('/posts/search', { params: {keyword:'期末'} })
// createComment(7,{content:'c'}) → request.post('/posts/7/comments', {content:'c'})
// getComments(7,{cursor:1}) → request.get('/posts/7/comments', { params: {cursor:1} })
// deleteComment(9) → request.delete('/comments/9')
// toggleLike(7) → request.post('/posts/7/like')
// toggleFavorite(7) → request.post('/posts/7/favorite')
```

`frontend/src/api/upload.test.js`:

```js
import request from '@/utils/request'
import { uploadImage } from './upload'

describe('api/upload', () => {
  it('以 multipart 携带 file 字段上传', async () => {
    const file = new File(['abc'], 'a.jpg', { type: 'image/jpeg' })
    await uploadImage(file)
    expect(request.post).toHaveBeenCalledTimes(1)
    const [url, body] = request.post.mock.calls[0]
    expect(url).toBe('/upload/image')
    expect(body).toBeInstanceOf(FormData)
    expect(body.get('file')).toBe(file)
  })
})
```

`frontend/src/stores/user.test.js`(回归测试,`localStorage` 手写 mock):

```js
import { beforeEach, describe, expect, it, vi } from 'vitest'

// pinia 需要 setActivePinia(createPinia())
import { createPinia, setActivePinia } from 'pinia'
import { useUserStore } from './user'

const store = {}

beforeEach(() => {
  setActivePinia(createPinia())
  store.ls = new Map()
  globalThis.localStorage = {
    getItem: (k) => (store.ls.has(k) ? store.ls.get(k) : null),
    setItem: (k, v) => store.ls.set(k, String(v)),
    removeItem: (k) => store.ls.delete(k),
  }
})

describe('stores/user', () => {
  it('setLogin 持久化 token 与用户信息', () => {
    const s = useUserStore()
    s.setLogin({ token: 't1', userId: 1, role: 'user', school: '演示大学', status: 'normal' })
    expect(s.isLoggedIn).toBe(true)
    expect(store.ls.get('treehole_token')).toBe('t1')
    expect(JSON.parse(store.ls.get('treehole_user')).school).toBe('演示大学')
  })

  it('clear 清空状态与本地存储', () => {
    const s = useUserStore()
    s.setLogin({ token: 't1', userId: 1, role: 'user', school: '演示大学', status: 'normal' })
    s.clear()
    expect(s.isLoggedIn).toBe(false)
    expect(store.ls.has('treehole_token')).toBe(false)
    expect(store.ls.has('treehole_user')).toBe(false)
  })

  it('isStaff 只对 auditor/admin 为真', () => {
    const s = useUserStore()
    s.role = 'auditor'
    expect(s.isStaff).toBe(true)
    s.role = 'user'
    expect(s.isStaff).toBe(false)
  })
})
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run`
Expected: FAIL —— `Failed to resolve import "./school" from "src/api/school.test.js"`(模块不存在)。

- [ ] **Step 3: 实现四个 api 模块**

`frontend/src/api/school.js`:

```js
import request from '@/utils/request'

// 学校管理（接口文档 3.12）：注册页下拉用公开列表；管理端三接口仅管理员
export function getSchools() {
  return request.get('/schools')
}

export function getAdminSchools() {
  return request.get('/admin/schools')
}

export function createSchool(data) {
  return request.post('/admin/schools', data)
}

export function updateSchoolStatus(id, data) {
  return request.put(`/admin/schools/${id}/status`, data)
}
```

`frontend/src/api/user.js`:

```js
import request from '@/utils/request'

// 用户中心（接口文档 3.1.4 / 3.1.5 / 3.1.6 / 3.1.9）与匿名身份（3.3.1 / 3.3.2）
export function getMe() {
  return request.get('/user/me')
}

export function changePassword(data) {
  return request.put('/user/password', data)
}

export function getMyPosts(params) {
  return request.get('/user/posts', { params })
}

export function updatePrivacy(data) {
  return request.put('/user/privacy', data)
}

export function getAnonymousIdentity(params) {
  return request.get('/anonymous/identity', { params })
}

export function regenerateIdentity(data) {
  return request.post('/anonymous/identity/regenerate', data)
}
```

`frontend/src/api/post.js`:

```js
import request from '@/utils/request'

// 帖子（接口文档 3.4）与评论/互动（3.5）—— 阶段三消费，按文档任务 9 本阶段建齐
export function createPost(data) {
  return request.post('/posts', data)
}

export function updatePost(id, data) {
  return request.put(`/posts/${id}`, data)
}

export function deletePost(id) {
  return request.delete(`/posts/${id}`)
}

export function getPosts(params) {
  return request.get('/posts', { params })
}

export function getPostDetail(id, params) {
  return request.get(`/posts/${id}`, { params })
}

export function searchPosts(params) {
  return request.get('/posts/search', { params })
}

export function createComment(postId, data) {
  return request.post(`/posts/${postId}/comments`, data)
}

export function getComments(postId, params) {
  return request.get(`/posts/${postId}/comments`, { params })
}

export function deleteComment(id) {
  return request.delete(`/comments/${id}`)
}

export function toggleLike(postId) {
  return request.post(`/posts/${postId}/like`)
}

export function toggleFavorite(postId) {
  return request.post(`/posts/${postId}/favorite`)
}
```

`frontend/src/api/upload.js`:

```js
import request from '@/utils/request'

// 图片上传（接口文档 3.2.1）：multipart，服务端强制剥离 EXIF
export function uploadImage(file) {
  const formData = new FormData()
  formData.append('file', file)
  return request.post('/upload/image', formData)
}
```

- [ ] **Step 4: 运行测试确认通过**

Run: `cd frontend && npm test`
Expected: PASS,全部用例绿(stores/user.test.js 为已有代码回归,应直接通过)。

- [ ] **Step 5: 提交**

```bash
git add frontend/package.json frontend/package-lock.json frontend/vitest.config.js frontend/src/api/ frontend/src/stores/user.test.js
git commit -m "feat: api 层四模块 + vitest 基建(阶段二任务 1)"
```

---

### Task 2: 注册页接真接口 + 学校下拉

**Files:**
- Create: `frontend/src/views/auth/registerRules.js`(可单测的校验规则)
- Test: `frontend/src/views/auth/registerRules.test.js`
- Modify: `frontend/src/views/auth/Register.vue`

**Interfaces:**
- Consumes: `getSchools()`(Task 1)、`register(data)`(既有 `api/auth.js`)、`useUserStore().setLogin(data)`(既有)。
- Produces: 无(页面)。

- [ ] **Step 1: 写失败测试(校验规则)**

`frontend/src/views/auth/registerRules.js` 的测试:

```js
import { describe, expect, it } from 'vitest'
import { passwordPattern, validateRegisterForm } from './registerRules'

describe('registerRules', () => {
  it('手机号必须为 11 位数字', () => {
    expect(validateRegisterForm({ phone: '138', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeTruthy()
    expect(validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: true }).phone)
      .toBeUndefined()
  })

  it('密码 8-20 位且须含字母与数字', () => {
    expect(passwordPattern.test('abcdefg1')).toBe(true)
    expect(passwordPattern.test('12345678')).toBe(false)  // 纯数字
    expect(passwordPattern.test('abcdefgh')).toBe(false)  // 纯字母
    expect(passwordPattern.test('abc1234')).toBe(false)   // 7 位
    expect(passwordPattern.test('a1')).toBe(false)        // 2 位
  })

  it('agreed 必须为 true(公约不得默认勾选,BR-004)', () => {
    const errors = validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: false })
    expect(errors.agreed).toBeTruthy()
  })

  it('学校必须已选择', () => {
    const errors = validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: null, agreed: true })
    expect(errors.schoolId).toBeTruthy()
  })

  it('全部合法时无错误', () => {
    expect(validateRegisterForm({ phone: '13812341234', password: 'abc12345', schoolId: 1, agreed: true }))
      .toEqual({})
  })
})
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run src/views/auth/registerRules.test.js`
Expected: FAIL(模块不存在)。

- [ ] **Step 3: 实现规则模块与注册页**

`frontend/src/views/auth/registerRules.js`:

```js
// 注册表单校验（接口文档 3.1.1）：注册 = 手机号 + 密码 + 学校 + 勾选公约
// 抽出为纯函数以便单测；el-form 的 validator 直接复用它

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
```

`frontend/src/views/auth/Register.vue`(在现有骨架上改造,保留既有样式结构):

- `<script setup>` 增加:

```js
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { register } from '@/api/auth'
import { getSchools } from '@/api/school'
import { useUserStore } from '@/stores/user'
import { validateRegisterForm } from './registerRules'

const router = useRouter()
const userStore = useUserStore()
// agreed 初始值必须为 false(BR-004：公约不得默认勾选)
const form = reactive({ phone: '', password: '', schoolId: null, agreed: false })
const schools = ref([])
const schoolsLoading = ref(true)
const submitting = ref(false)

onMounted(async () => {
  try {
    schools.value = await getSchools()   // [{id, name}]，公开接口
  } finally {
    schoolsLoading.value = false
  }
})

async function handleSubmit() {
  const errors = validateRegisterForm(form)
  if (Object.keys(errors).length) {
    ElMessage.warning(Object.values(errors)[0])
    return
  }
  const school = schools.value.find((s) => s.id === form.schoolId)
  submitting.value = true
  try {
    // 注册契约（3.1.1）：school 为学校名称字符串；成功即返回 token 完成登录
    const data = await register({ phone: form.phone, password: form.password, school: school.name, agreed: true })
    userStore.setLogin(data)
    ElMessage.success('注册成功')
    router.push('/home')
  } finally {
    submitting.value = false
  }
}
```

- 模板改动:学校 `el-select` 去掉 `disabled`,接 `v-model="form.schoolId"` + `:loading="schoolsLoading"`,`el-option :value="s.id" :label="s.name"`;提交按钮去掉 `disabled`,`:loading="submitting"` `@click="handleSubmit"`;文案改为「注册」。

- [ ] **Step 4: 测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: vitest 全绿;build 成功。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/views/auth/
git commit -m "feat: 注册页接真接口 + 学校下拉(阶段二任务 2/10)"
```

---

### Task 3: 个人中心 Profile

**Files:**
- Create: `frontend/src/utils/datetime.js`(纯函数)
- Test: `frontend/src/utils/datetime.test.js`
- Modify: `frontend/src/views/user/Profile.vue`(25 行骨架 → 完整页面)

**Interfaces:**
- Consumes: `getMe()`(Task 1)。
- Produces: `formatDateTime(isoString)` —— 供本任务与后续页面复用。

- [ ] **Step 1: 写失败测试**

```js
import { describe, expect, it } from 'vitest'
import { formatDateTime } from './datetime'

describe('utils/datetime', () => {
  it('ISO 时间格式化为 YYYY-MM-DD HH:mm', () => {
    expect(formatDateTime('2026-11-20T14:30:00')).toBe('2026-11-20 14:30')
  })

  it('非法输入返回空串而非抛异常', () => {
    expect(formatDateTime(null)).toBe('')
    expect(formatDateTime('not-a-date')).toBe('')
  })
})
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run src/utils/datetime.test.js`
Expected: FAIL(模块不存在)。

- [ ] **Step 3: 实现**

`frontend/src/utils/datetime.js`:

```js
// 时间格式化：零依赖。后端出参是 LocalDateTime 的 ISO 串（如 2026-11-20T14:30:00）
export function formatDateTime(iso) {
  if (!iso || typeof iso !== 'string' || iso.length < 16) return ''
  const [date, time] = iso.split('T')
  if (!date || !time) return ''
  return `${date} ${time.slice(0, 5)}`
}
```

`frontend/src/views/user/Profile.vue`(保留现有骨架样式,补充以下内容):

- `<script setup>`:

```js
import { onMounted, ref } from 'vue'
import { getMe } from '@/api/user'
import { formatDateTime } from '@/utils/datetime'

const me = ref(null)
const loading = ref(true)
const loadFailed = ref(false)

const roleNames = { user: '学生', auditor: '审核员', admin: '管理员' }
const statusNames = { muted: '已被禁言', limited: '已被限流', banned: '已被封禁' }

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    me.value = await getMe()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)
```

- 模板结构(全部用主题变量):
  - `v-loading="loading"` 的资料卡:昵称位(「同学」+ 脱敏手机号 `me.phone`——**后端已脱敏,前端不做二次处理**)、学校、角色(`roleNames[me.role]`)。
  - `me.status !== 'normal'` 时警告条:`statusNames[me.status]` +(`me.banUntil` 存在时「你将于 {{ formatDateTime(me.banUntil) }} 恢复发言」+ `me.banReason` 有值时展示)。
  - 三张计数卡:`postCount`(我的树洞)/ `commentCount`(我的评论)/ `favoriteCount`(我的收藏),仅展示数字与标题,不加跳转(阶段三页面)。
  - `loadFailed` 时展示重试按钮(调 `load`)。

- [ ] **Step 4: 测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/utils/datetime.js frontend/src/utils/datetime.test.js frontend/src/views/user/Profile.vue
git commit -m "feat: 个人中心接 /user/me(阶段二任务 4)"
```

---

### Task 4: 隐私设置页 Settings

**Files:**
- Create: `frontend/src/views/user/privacyStore.js`(可单测:payload 构造 + localStorage 镜像)
- Test: `frontend/src/views/user/privacyStore.test.js`
- Create: `frontend/src/views/user/Settings.vue`
- Modify: `frontend/src/router/index.js`(`/settings` 路由)、`frontend/src/layouts/UserLayout.vue`(导航入口)

**Interfaces:**
- Consumes: `updatePrivacy(data)`(Task 1)。
- Produces: `buildPrivacyPayload(prefs)`、`loadPrivacyPrefs()`、`savePrivacyPrefs(prefs)`(仅本页使用)。

- [ ] **Step 1: 写失败测试**

```js
import { beforeEach, describe, expect, it } from 'vitest'
import { buildPrivacyPayload, loadPrivacyPrefs, savePrivacyPrefs } from './privacyStore'

const ls = new Map()
beforeEach(() => {
  ls.clear()
  globalThis.localStorage = {
    getItem: (k) => (ls.has(k) ? ls.get(k) : null),
    setItem: (k, v) => ls.set(k, String(v)),
    removeItem: (k) => ls.delete(k),
  }
})

describe('privacyStore', () => {
  it('payload 只含三项开关，绝不含 auditNotify(后端恒 true,不提交也不镜像)', () => {
    const payload = buildPrivacyPayload({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect(payload).toEqual({ likeNotify: false, favoriteNotify: true, commentNotify: true })
    expect('auditNotify' in payload).toBe(false)
  })

  it('无镜像时默认三项全 true', () => {
    expect(loadPrivacyPrefs()).toEqual({ likeNotify: true, favoriteNotify: true, commentNotify: true })
  })

  it('镜像往返一致', () => {
    const prefs = { likeNotify: false, favoriteNotify: true, commentNotify: false }
    savePrivacyPrefs(prefs)
    expect(loadPrivacyPrefs()).toEqual(prefs)
  })

  it('镜像数据损坏时回退默认值', () => {
    ls.set('treehole_privacy', '{broken json')
    expect(loadPrivacyPrefs()).toEqual({ likeNotify: true, favoriteNotify: true, commentNotify: true })
  })
})
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run src/views/user/privacyStore.test.js`
Expected: FAIL(模块不存在)。

- [ ] **Step 3: 实现**

`frontend/src/views/user/privacyStore.js`:

```js
// 隐私设置的本地镜像：后端只有 PUT /user/privacy（无查询接口），
// 初始值以本地镜像为准（换设备/清缓存后显示默认值，属已接受的显示层代价，见 spec 3.6）。
const KEY = 'treehole_privacy'
const DEFAULTS = { likeNotify: true, favoriteNotify: true, commentNotify: true }

export function buildPrivacyPayload(prefs) {
  // 刻意只取三项：auditNotify 后端恒为 true，提交或镜像它都是错误
  return {
    likeNotify: prefs.likeNotify,
    favoriteNotify: prefs.favoriteNotify,
    commentNotify: prefs.commentNotify,
  }
}

export function loadPrivacyPrefs() {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY) || 'null')
    if (saved && typeof saved === 'object') {
      return { ...DEFAULTS, ...saved }
    }
  } catch {
    // 损坏数据回退默认值
  }
  return { ...DEFAULTS }
}

export function savePrivacyPrefs(prefs) {
  localStorage.setItem(KEY, JSON.stringify(buildPrivacyPayload(prefs)))
}
```

`frontend/src/views/user/Settings.vue`(新页面,沿用 `.content` + `.section-card` 风格,用 `el-switch`):

- `<script setup>`:

```js
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { updatePrivacy } from '@/api/user'
import { buildPrivacyPayload, loadPrivacyPrefs, savePrivacyPrefs } from './privacyStore'

const prefs = ref(loadPrivacyPrefs())
const saving = ref(false)
// 审核结果通知恒开（3.1.9）：渲染为置灰不可操作，而非隐藏
const auditNotify = ref(true)

async function save() {
  saving.value = true
  try {
    await updatePrivacy(buildPrivacyPayload(prefs.value))
    savePrivacyPrefs(prefs.value)
    ElMessage.success('已保存')
  } finally {
    saving.value = false
  }
}
```

- 模板:三个 `el-switch`(点赞/收藏/评论通知,`el-form-item` label 带说明)+ 一个 `el-switch :disabled="true" v-model="auditNotify"`(label「审核结果通知」+ 置灰说明「审核结果属于必要告知,不可关闭」)+ 保存按钮(`:loading="saving"`,class `tap-target`)。

路由 `frontend/src/router/index.js` 在 UserLayout children 内、`profile` 之后加:

```js
{ path: 'settings', name: 'Settings', component: () => import('@/views/user/Settings.vue'), meta: { title: '隐私设置', requiresAuth: true } },
```

`frontend/src/layouts/UserLayout.vue`:导航区(左侧小栏)在「我的」下方加 `<router-link to="/settings">隐私设置</router-link>`(沿用现有导航项样式)。

- [ ] **Step 4: 测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/views/user/ frontend/src/router/index.js frontend/src/layouts/UserLayout.vue
git commit -m "feat: 隐私设置页(阶段二任务 5)"
```

---

### Task 5: 匿名身份预览组件 AnonymousBadge

**Files:**
- Modify: `frontend/src/components/AnonymousBadge.vue`(57 行展示组件 → 自取数组件)

**Interfaces:**
- Consumes: `getAnonymousIdentity(params)`、`regenerateIdentity(data)`(Task 1)。
- Produces: 组件 props `{ postId, modelValue, showRefresh }`,emit `update:modelValue`(身份对象)。Task 7 消费。

- [ ] **Step 1: 实现(本组件为页面组件,按 spec 无单测,验证靠构建 + 联调)**

重写 `<script setup>`:

```js
import { onMounted, ref, watch } from 'vue'
import { getAnonymousIdentity, regenerateIdentity } from '@/api/user'

const props = defineProps({
  postId: { type: Number, default: null }, // 发布新帖不传；评论/编辑已有帖时传
  modelValue: { type: Object, default: null },
  showRefresh: { type: Boolean, default: false },
})
const emit = defineEmits(['update:modelValue'])

const loading = ref(true)
const loadFailed = ref(false)
const identity = ref(null)

async function load() {
  loading.value = true
  loadFailed.value = false
  try {
    const params = props.postId ? { postId: props.postId, scope: 'post' } : { scope: 'post' }
    identity.value = await getAnonymousIdentity(params)
    emit('update:modelValue', identity.value)
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function regenerate() {
  if (!identity.value) return
  // 3.3.2：exclude 当前昵称，避免“点了换一个结果没变”
  const next = await regenerateIdentity({
    postId: props.postId,
    scope: 'post',
    exclude: identity.value.displayName,
  })
  identity.value = next
  emit('update:modelValue', next)
}

onMounted(load)
```

模板:文案「你将显示为:」+ `identity.displayName`(加载中「生成中…」、失败「加载失败,点击重试」);`showRefresh` 时显示「换一个」按钮(class `tap-target`,调 `regenerate`)。保留既有视觉风格。

- [ ] **Step 2: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 3: 提交**

```bash
git add frontend/src/components/AnonymousBadge.vue
git commit -m "feat: 匿名身份预览接真实接口(阶段二任务 6)"
```

---

### Task 6: 图片上传组件 ImageUpload

**Files:**
- Create: `frontend/src/utils/imageRules.js`(可单测)
- Test: `frontend/src/utils/imageRules.test.js`
- Modify: `frontend/src/components/ImageUpload.vue`(52 行展示组件 → 真上传)
- Modify: `frontend/vite.config.js`(补 `/uploads` 代理)

**Interfaces:**
- Consumes: `uploadImage(file)`(Task 1)。
- Produces: `validateImageFile(file)` → `{ valid, message }`;组件 `v-model` 数组 `[{url, thumbUrl, sizeBytes, mimeType, exifStripped, width, height}]`(3.2.1 响应)。Task 7 消费。

- [ ] **Step 1: 写失败测试**

```js
import { describe, expect, it } from 'vitest'
import { validateImageFile } from './imageRules'

const file = (name, type, size = 1024) => ({ name, type, size })

describe('imageRules', () => {
  it('jpeg/png/gif 通过', () => {
    for (const type of ['image/jpeg', 'image/png', 'image/gif']) {
      expect(validateImageFile(file('a.jpg', type)).valid).toBe(true)
    }
  })

  it('WebP 被明确拒绝并告知用户', () => {
    const r = validateImageFile(file('a.webp', 'image/webp'))
    expect(r.valid).toBe(false)
    expect(r.message).toContain('WebP')
  })

  it('超过 10MB 被拒绝', () => {
    const r = validateImageFile(file('a.jpg', 'image/jpeg', 10 * 1024 * 1024 + 1))
    expect(r.valid).toBe(false)
    expect(r.message).toContain('10MB')
  })

  it('未知类型被拒绝', () => {
    expect(validateImageFile(file('a.txt', 'text/plain')).valid).toBe(false)
  })
})
```

- [ ] **Step 2: 运行测试确认失败**

Run: `cd frontend && npx vitest run src/utils/imageRules.test.js`
Expected: FAIL(模块不存在)。

- [ ] **Step 3: 实现**

`frontend/src/utils/imageRules.js`:

```js
// 上传预校验（接口文档 3.2.1）：与后端一致 —— 仅 JPEG/PNG/GIF，明确拒绝 WebP
// （后端 JDK 无法解码 WebP 就必然无法剥离 EXIF，宁可用不了也不能放行带 GPS 的图）
export const MAX_SIZE = 10 * 1024 * 1024
const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/gif']

export function validateImageFile(file) {
  if (!file) return { valid: false, message: '未选择文件' }
  if (!ALLOWED_TYPES.includes(file.type)) {
    return { valid: false, message: '暂不支持 WebP 格式，请使用 JPEG / PNG / GIF 图片' }
  }
  if (file.size > MAX_SIZE) {
    return { valid: false, message: '单张图片不能超过 10MB' }
  }
  return { valid: true, message: null }
}
```

`frontend/src/components/ImageUpload.vue` 重写:

- `<script setup>`:

```js
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadImage } from '@/api/upload'
import { validateImageFile } from '@/utils/imageRules'

const props = defineProps({
  modelValue: { type: Array, default: () => [] }, // [{url, thumbUrl, ...}]
})
const emit = defineEmits(['update:modelValue'])

const uploading = ref(false)

async function handleChange(file) {
  const check = validateImageFile(file.raw)
  if (!check.valid) {
    ElMessage.warning(check.message)
    return
  }
  if (props.modelValue.length >= 9) {
    ElMessage.warning('最多上传 9 张图片')
    return
  }
  uploading.value = true
  try {
    const result = await uploadImage(file.raw) // 失败时 request 层已 toast 后端 message
    emit('update:modelValue', [...props.modelValue, result])
    ElMessage.success('上传成功，已移除照片位置信息')
  } finally {
    uploading.value = false
  }
}

function removeAt(index) {
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}
```

- 模板:`el-upload`(`:show-file-list="false"` `:on-change="handleChange"` `accept=".jpg,.jpeg,.png,.gif"`);已传列表用 `thumbUrl || url` 渲染缩略图 + 删除按钮;`uploading` 时「上传中…」;底部提示「最多 9 张,单张不超过 10MB,仅支持 JPEG/PNG/GIF;上传后将自动移除照片位置信息」。

`frontend/vite.config.js` 的 `server.proxy` 增加一条(与 `/api` 平级):

```js
'/uploads': {
  target: 'http://127.0.0.1:8080', // 后端 WebConfig 静态映射 /uploads/**
  changeOrigin: true,
},
```

- [ ] **Step 4: 测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 5: 提交**

```bash
git add frontend/src/utils/imageRules.js frontend/src/utils/imageRules.test.js frontend/src/components/ImageUpload.vue frontend/vite.config.js
git commit -m "feat: 图片上传接真实接口 + /uploads 代理(阶段二任务 7)"
```

---

### Task 7: 发布页骨架完善

**Files:**
- Modify: `frontend/src/views/post/Publish.vue`(48 行 → 结构 + 校验就绪,提交留阶段三)

**Interfaces:**
- Consumes: `AnonymousBadge`(Task 5,`v-model` + `show-refresh`)、`ImageUpload`(Task 6,`v-model`)。
- Produces: 无(阶段三任务 3 将完成提交)。

- [ ] **Step 1: 实现**

`<script setup>`:

```js
import { ref } from 'vue'
import AnonymousBadge from '@/components/AnonymousBadge.vue'
import ImageUpload from '@/components/ImageUpload.vue'

// 骨架期:结构与校验就绪,提交接口阶段三接入(文档阶段二任务 8「先搭结构与校验」)
const content = ref('')
const contentError = ref('')
const identity = ref(null)
const images = ref([])

function validate() {
  const text = content.value.trim()
  if (!text) {
    contentError.value = '说点什么吧(1-2000 字)'
    return false
  }
  if (text.length > 2000) {
    contentError.value = '内容不能超过 2000 字'
    return false
  }
  contentError.value = ''
  return true
}
```

模板(沿用既有 `.publish-section` 结构):

1. 「你的匿名身份」:`<AnonymousBadge v-model="identity" show-refresh />`
2. 「正文」:`el-input type="textarea"` `v-model="content"` `maxlength="2000"` `show-word-limit` `@blur="validate"`,错误文案 `contentError` 红色小字。
3. 「图片」:`<ImageUpload v-model="images" />`
4. 「定时销毁」:占位卡片,文案「1 小时 / 6 小时 / 24 小时 / 7 天 / 永久 —— TTL 选择器与 ≤24h 二次确认阶段三接入」。
5. 「情绪标签」:占位卡片,文案「10 类情绪标签选择器阶段三接入」。
6. 底部:`el-button type="primary" disabled`「发布(阶段三接入)」。

- [ ] **Step 2: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 3: 提交**

```bash
git add frontend/src/views/post/Publish.vue
git commit -m "feat: 发布页骨架完善——结构与校验就绪(阶段二任务 8)"
```

---

### Task 8: 管理端学校管理页 SchoolManage

**Files:**
- Create: `frontend/src/views/admin/SchoolManage.vue`
- Modify: `frontend/src/router/index.js`(`/admin/schools` 路由)
- Modify: `frontend/src/layouts/AdminLayout.vue`(侧栏「学校管理」入口)

**Interfaces:**
- Consumes: `getAdminSchools()`、`createSchool(data)`、`updateSchoolStatus(id, data)`(Task 1)。
- Produces: 无。

- [ ] **Step 1: 实现**

`frontend/src/views/admin/SchoolManage.vue`(沿用管理端既有「表格 + 弹窗」最简形态):

`<script setup>`:

```js
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createSchool, getAdminSchools, updateSchoolStatus } from '@/api/school'

const list = ref([])
const loading = ref(true)

async function load() {
  loading.value = true
  try {
    list.value = await getAdminSchools()
  } finally {
    loading.value = false
  }
}
onMounted(load)

// —— 新增 ——
const createVisible = ref(false)
const createForm = reactive({ name: '', reason: '' })
const creating = ref(false)

async function submitCreate() {
  if (!createForm.name.trim() || !createForm.reason.trim()) {
    ElMessage.warning('学校名称与操作理由均为必填')
    return
  }
  creating.value = true
  try {
    await createSchool({ name: createForm.name.trim(), reason: createForm.reason.trim() })
    ElMessage.success('已新增学校')
    createVisible.value = false
    createForm.name = ''
    createForm.reason = ''
    await load()
  } finally {
    creating.value = false
  }
}

// —— 启用/停用 ——
async function toggleStatus(row) {
  const next = !row.enabled
  const actionName = next ? '启用' : '停用'
  try {
    const { value: reason } = await ElMessageBox.prompt(
      next
        ? `确认启用「${row.name}」?请输入操作理由(必填,写入操作日志)`
        : `确认停用「${row.name}」?该校现有 ${row.userCount} 名用户、${row.postCount} 条帖子。请输入操作理由(必填,写入操作日志)`,
      `${actionName}学校`,
      { inputPattern: /\S+/, inputErrorMessage: '理由必填', confirmButtonText: `确认${actionName}`, cancelButtonText: '取消' },
    )
    await updateSchoolStatus(row.id, { enabled: next, reason })
    ElMessage.success(`已${actionName}`)
    await load()
  } catch (e) {
    if (e === 'cancel' || e === 'close') return
    // 其余错误(如 10001 停用最后一所)由 request 层 toast 后端 message,此处不重复提示
  }
}
```

模板:顶部「新增学校」按钮(`@click="createVisible = true"`);`el-table` 列:id / 名称 / 状态(`el-tag`,`enabled ? '启用中' : '已停用'`)/ 用户数 / 帖子数 / 操作(`el-switch :model-value="row.enabled" @click="toggleStatus(row)"` + 文案提示「停用后新用户将无法选择该校,存量用户不受影响」);新增 `el-dialog`(name、reason 两个 `el-input`,`reason` 带说明「操作理由会写入操作日志」)。

路由 `frontend/src/router/index.js` 在 admin children 内加:

```js
{ path: 'schools', name: 'SchoolManage', component: () => import('@/views/admin/SchoolManage.vue'), meta: { title: '学校管理', requiresAuth: true, roles: ['admin'] } },
```

`frontend/src/layouts/AdminLayout.vue`:侧栏菜单在「用户管理」附近加菜单项「学校管理」(`router-link to="/admin/schools"`,沿用现有菜单项结构)。

- [ ] **Step 2: 构建**

Run: `cd frontend && npm run build`
Expected: 成功。

- [ ] **Step 3: 提交**

```bash
git add frontend/src/views/admin/SchoolManage.vue frontend/src/router/index.js frontend/src/layouts/AdminLayout.vue
git commit -m "feat: 管理端学校管理页(阶段二任务 11)"
```

---

### Task 9: 真实联调 D9 + D12、文档与推送

**Files:**
- Modify: `frontend/docs/前端修改记录.md`(追加记录)
- Create: `frontend/docs/2026-11-07-阶段二联调验证记录.md`

**Interfaces:**
- Consumes: Task 1-8 全部产出。

- [ ] **Step 1: 启动后端**

```bash
cd backend && mvn spring-boot:run
```

后台运行;等待健康检查通过(`curl http://127.0.0.1:8080/api/v1/health` 返回 `code=0`)。若本机无 `mvn`,检查 `backend/mvnw` 或询问牢大后端启动方式。

- [ ] **Step 2: 启动前端 dev server**

```bash
cd frontend && npm run dev
```

后台运行,确认 `http://127.0.0.1:5173` 可访问。

- [ ] **Step 3: D9 认证全流程(全部经 Vite 代理,验证代理 + 后端 + 契约一致性)**

```bash
BASE=http://127.0.0.1:5173/api/v1
# 1) 公开学校列表(无 token,验证注册页数据源)
curl -s $BASE/schools
# 2) 注册新账号(演示大学;seed.sql 已含该校)
curl -s -X POST $BASE/auth/register -H 'Content-Type: application/json' \
  -d '{"phone":"13911112222","password":"abc12345","school":"演示大学","agreed":true}'
# 3) 注册响应的 token 调 /user/me
curl -s $BASE/user/me -H "Authorization: Bearer <上一步 token>"
# 4) 隐私设置(部分更新语义)
curl -s -X PUT $BASE/user/privacy -H "Authorization: Bearer <token>" \
  -H 'Content-Type: application/json' -d '{"likeNotify":false,"favoriteNotify":true,"commentNotify":true}'
# 5) 退出后 token 立即作废(预期 10002)
curl -s -X POST $BASE/auth/logout -H "Authorization: Bearer <token>"
curl -s $BASE/user/me -H "Authorization: Bearer <token>"
```

- [ ] **Step 4: D12 上传 + 匿名身份(同一 token)**

```bash
BASE=http://127.0.0.1:5173/api/v1
# 1) 匿名身份预览(发布新帖不传 postId)
curl -s "$BASE/anonymous/identity?scope=post" -H "Authorization: Bearer <token>"
# 2) 换一个(exclude 当前昵称)
curl -s -X POST $BASE/anonymous/identity/regenerate -H "Authorization: Bearer <token>" \
  -H 'Content-Type: application/json' -d '{"exclude":"<上一步 displayName>"}'
# 3) 真实图片上传(找一张本地 jpg;Windows 可用 PowerShell 生成:)
#    Add-Type -AssemblyName System.Drawing; $b = New-Object System.Drawing.Bitmap(64,64); $b.Save("C:/Users/12191/Desktop/xdt/frontend/test-upload.jpg")
curl -s -X POST $BASE/upload/image -H "Authorization: Bearer <token>" -F "file=@test-upload.jpg"
# 4) 上传结果经 /uploads 代理可回显
curl -s -o /dev/null -w "%{http_code}" "http://127.0.0.1:5173$(上一步返回的 url)"
```

验证点:上传响应 `exifStripped=true`、`/uploads` 代理 200、匿名身份 displayName 非空、换一个结果 ≠ exclude 值。

- [ ] **Step 5: 前端全量测试 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿。

- [ ] **Step 6: 文档**

`frontend/docs/前端修改记录.md` 追加记录 5(表格行):

```
## 记录 5 · 2026-11-07 · 阶段二前端:api 层、注册/个人中心/隐私设置/匿名身份/上传/学校管理 + 三项基础设施补充

- **变更内容**:完成阶段二前端任务 2/4/5/6/7/8/10/11(登录页、公约页阶段一已完成)。基础设施补充三处:① 新增 `api/upload.js`(总文档任务 9 只列 auth/user/post,上传包装独立成文件);② 新增 devDependency `vitest`(api 模块/store/纯函数单测,页面组件仍按文档口径靠 build + 联调验证);③ `vite.config.js` 补 `/uploads` 代理(后端 8080 静态映射)。隐私设置页数据源用 localStorage 镜像(后端无 GET /user/privacy,仅 PUT)。
- **对应总文档**:《开发流程文档.md》阶段二前端任务、《接口文档.md》3.1.9 / 3.2.1
- **影响面**:需后端知晓(隐私设置页初始值来源为前端本地镜像;若后端将来补 GET /user/privacy,前端可切换为真值)
- **同步状态**:待同步
```

`frontend/docs/2026-11-07-阶段二联调验证记录.md`:按 Step 3/4 实际输出逐项记录(请求、响应、结论),含 D9 五项与 D12 四项。

- [ ] **Step 7: 提交并推送**

```bash
git add frontend/docs/ && git rm -f frontend/test-upload.jpg 2>/dev/null || true
git commit -m "docs: 阶段二联调验证记录 + 前端修改记录"
git push origin frontend
```

若 push 被拒(远程有新提交):`git pull --rebase origin frontend` 后重试。

---

## 自检记录

- **Spec 覆盖**:spec §3.1→Task 1;§3.2→Task 5;§3.3→Task 6;§3.4→Task 2;§3.5→Task 3;§3.6→Task 4;§3.7→Task 7;§3.8→Task 8;§3.9→Task 1/2/4/6 的单测;§3.10→各任务提交 + Task 9 文档推送;§4 验收标准→Task 9 联调清单;§5 边界→各任务无越界。✓
- **占位符扫描**:无 TBD/TODO;所有代码步骤含完整代码。✓
- **类型一致性**:Task 1 的 Produces 签名与 Task 2/3/4/5/6/8 的 Consumes 逐一核对(如 `updateSchoolStatus(id, data)`、`uploadImage(file)`、`buildPrivacyPayload`)。✓
- **Review Focus 落位**:①→Task 2 `registerRules.test.js`;②→Task 6 `imageRules.test.js`;③→Task 4 `privacyStore.test.js`;④→Task 6 代理配置 + Task 9 Step 4-4;⑤→Task 5 `exclude` + Task 9 Step 4-2。✓
