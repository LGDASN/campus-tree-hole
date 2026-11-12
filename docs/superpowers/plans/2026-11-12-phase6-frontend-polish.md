# 阶段六前端打磨(收口 + 移动端 + 空态 + 离线验证)实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 按阶段六 spec 收口全部 deferred minors(9+2 项)、完成 375px 移动端适配修补、空状态/加载态全站复核补漏、三种离线故障场景实测并成文。

**Architecture:** 现有 Vue 3 + Vite 5 + Element Plus 2.8 + Pinia 前端,零新增依赖。改动集中在:组件级修补(CommentList/PostCard/ReportDialog/ReportReasonPicker/UserLayout/AdminLayout)、工具纯函数(parseScore,唯一 TDD 面)、全局样式(main.css 移动端规则)、管理端两页(AuditDetail/WordManage)、mock 适配器对齐(helpText)。验证面 = vitest + build + 375px 走查 + 真实后端实测记录。

**Tech Stack:** Vue 3.4 / Vite 5 / Element Plus 2.8 / Pinia 2 / vue-router 4 / vitest 3.2(node 环境,无组件测试设施);后端仅运行验证(backend 分支代码,勿改)。

**Spec:** `docs/superpowers/specs/2026-11-12-phase6-frontend-design.md`(阶段六前端实施设计)

## Global Constraints

- **只改 `frontend/` 与文档;不修改任何后端代码;后端仅用于验证。**(spec §3)
- **零新增依赖。**(spec §2.2)
- **TDD 仅 `parseScore`;其余为组件/样式级修改,以 build + 走查 + 实测记录验证。**(spec §3)
- **阶段四 mock 语义类 deferred minors(emotionTag 渲染、enabled 筛选之外)维持演示层定位,不扩大 mock 保真度。**(spec §2.1)
- 验收:vitest 全绿、`npm run build` 通过、dist 零 mock 标识、走查/修补记录 + 离线验证记录两份文档成文、全部修改提交并推送 `frontend` 分支。(spec §4)
- 提交信息:`fix:`/`feat:`/`docs:` + 中文简述,结尾加 `Co-Authored-By: Claude Code <noreply@anthropic.com>`。
- 命令工作目录:`frontend/`(测试 `npm test`、构建 `npm run build`)。
- 契约已核实(backend 分支,只读):`POST /reports` 响应含 `helpText`(ReportSubmitResponse.java:44);`GET /health` 的 `data.redis.status` 为 `UP`/`DOWN`(HealthController.java:68-86);审核详情继承 `AuditPostVO` 含 `emotionTag`;`GET /words` 支持 `enabled` 参数(WordService.java:35)。
- 本机环境:Windows 服务 `Redis`(Running)、`MySQL57`(Running)。

## Review Focus

| # | 输入/条件 | 期望行为 | 钉在哪个任务 |
|---|---|---|---|
| 1 | 375px 下打开举报/处置弹窗、管理端表格页 | 弹窗 92% 宽、无横向溢出、el-table 自带横向滚动 | Task 10 走查清单 |
| 2 | 分数筛选输入 `''`/全角/`1e-2`/`1.5`/`abc` | 空=不过滤;合法数值=传 number;其余=warning 且不发请求、NaN 永不上行 | Task 1 测试 |
| 3 | 后端返回 `crisisIntervention=true` 但 `helpText` 为 null/缺失 | 回退前端 CRISIS_TEXT,危机卡仍正常展示 | Task 6 mock 测试 + 走查 |
| 4 | 登出后立刻重新登录另一账号 | 通知角标清零,不残留上一账号未读数 | Task 2 走查 |
| 5 | WordManage 启用筛选 `'true'/'false'` | 前端传 boolean、mock 字符串比较语义一致、真实后端同参数可用 | Task 9 adapter 测试 |

---

### Task 0: 基线留证 + spec 文档入库

**Files:**
- Commit: `docs/superpowers/specs/2026-11-12-phase6-frontend-design.md`(已存在,未入库)

- [ ] **Step 1: 跑基线测试**

Run: `cd frontend && npm test`
Expected: 全绿,记录测试总数(基线约 107/107,以实际输出为准,写入 Task 13 收尾对比)

- [ ] **Step 2: 跑基线构建**

Run: `cd frontend && npm run build`
Expected: 构建成功

- [ ] **Step 3: 提交 spec 文档**

```bash
git add docs/superpowers/specs/2026-11-12-phase6-frontend-design.md
git commit -m "docs: 阶段六前端实施设计 spec(范围已确认:deferred minors 收口+移动端+空态+离线验证)"
```

### Task 1: parseScore 纯函数(TDD)(spec 2.1-⑦)

**Files:**
- Create: `frontend/src/utils/parseScore.js`
- Test: `frontend/src/utils/parseScore.test.js`
- Modify: `frontend/src/views/admin/AiLabels.vue`(reload 校验 + fetcher 传参)

**Interfaces:**
- Produces: `parseScore(input: string|null|undefined) -> number | undefined | null` —— `undefined`=空/未填(不过滤);`null`=非法(调用方须 warning 并中止);`number`=合法且 ∈[0,1]。规则:先 `String(input).trim()`,空串→undefined;`Number()` 后 `Number.isFinite` 且 0≤n≤1 才返回 n,否则 null。

- [ ] **Step 1: 写失败测试**

```js
// frontend/src/utils/parseScore.test.js
import { describe, expect, it } from 'vitest'
import { parseScore } from './parseScore'

describe('utils/parseScore', () => {
  it('空输入返回 undefined(不过滤)', () => {
    expect(parseScore('')).toBeUndefined()
    expect(parseScore('   ')).toBeUndefined()
    expect(parseScore(null)).toBeUndefined()
    expect(parseScore(undefined)).toBeUndefined()
  })
  it('合法值与边界返回 number', () => {
    expect(parseScore('0')).toBe(0)
    expect(parseScore('1')).toBe(1)
    expect(parseScore('0.5')).toBe(0.5)
    expect(parseScore('1e-2')).toBeCloseTo(0.01)
  })
  it('非数字返回 null', () => {
    expect(parseScore('abc')).toBeNull()
    expect(parseScore('0.5x')).toBeNull()
    expect(parseScore('NaN')).toBeNull()
    expect(parseScore('Infinity')).toBeNull()
  })
  it('越界返回 null', () => {
    expect(parseScore('-0.1')).toBeNull()
    expect(parseScore('1.5')).toBeNull()
  })
})
```

- [ ] **Step 2: 跑测试确认失败**

Run: `cd frontend && npx vitest run src/utils/parseScore.test.js`
Expected: FAIL(找不到模块 `./parseScore`)

- [ ] **Step 3: 实现 `parseScore` 于 `frontend/src/utils/parseScore.js`**

按 Interfaces 的规则实现;文件头注释「阶段六 deferred minor ⑦:AiLabels 分数筛选 NaN 防御,纯函数」。

- [ ] **Step 4: 跑测试确认通过**

Run: `cd frontend && npx vitest run src/utils/parseScore.test.js`
Expected: PASS(4 个用例)

- [ ] **Step 5: 接入 `AiLabels.vue`**

两处:
1. fetcher 的 minScore/maxScore 由 `Number(x.value)` 改为 `parseScore(x.value) ?? undefined`(null 与 undefined 一律不上行,NaN 永不出现在请求参数);
2. `reload()` 顶部加前置校验:`min = parseScore(minScore.value)`、`max = parseScore(maxScore.value)`;任一为 `null` → `ElMessage.warning('分数需为 0-1 之间的数字')` 并 return;两者均非空且 `min > max` → `ElMessage.warning('最低分不能大于最高分')` 并 return;校验通过才 `await feed.reset()`。

- [ ] **Step 6: 全量回归**

Run: `cd frontend && npm test`
Expected: 全绿(基线数 + 4)

- [ ] **Step 7: Commit**

```bash
git add frontend/src/utils/parseScore.js frontend/src/utils/parseScore.test.js frontend/src/views/admin/AiLabels.vue
git commit -m "fix: AiLabels 分数筛选 NaN 校验,抽 parseScore 纯函数(TDD,阶段六 minor ⑦)"
```

### Task 2: UserLayout 守卫注销 + 双布局登出清通知(spec 2.1-③④)

**Files:**
- Modify: `frontend/src/layouts/UserLayout.vue`(行 107-112 的 onMounted/afterEach;行 134-142 的 handleLogout)
- Modify: `frontend/src/layouts/AdminLayout.vue`(行 44-52 的 handleLogout + script 导入)

**Interfaces:**
- Consumes: `useNotificationStore().clear()`(已存在,`frontend/src/stores/notification.js:12`);`router.afterEach` 返回的注销函数。

- [ ] **Step 1: 改 UserLayout 守卫注册/注销**

`router.afterEach(...)` 移入 `onMounted`,返回值存 `offAfterEach`;新增 `onBeforeUnmount(() => offAfterEach?.())`(从 `vue` 补导入 `onBeforeUnmount`)。行为不变:登录态下路由切换校准未读数。

- [ ] **Step 2: UserLayout 登出清通知**

`handleLogout` 中 `userStore.clear()` 之后加 `notificationStore.clear()`(清除未读角标残留,防下一账号看到上一账号未读数)。

- [ ] **Step 3: AdminLayout 登出清通知**

同样在 `userStore.clear()` 后加 `notificationStore.clear()`;script 中补 `import { useNotificationStore } from '@/stores/notification'` 与 `const notificationStore = useNotificationStore()`。

- [ ] **Step 4: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 5: 走查留证(入 Task 10/11 走查文档)**

mock 模式起 dev server:登录 → 顶栏 Network 面板确认每次路由切换仅 1 次 `/notifications/unread-count`(守卫未累加);退出 → 重新登录另一账号 → 角标从 0 开始。记录到走查文档。

- [ ] **Step 6: Commit**

```bash
git add frontend/src/layouts/UserLayout.vue frontend/src/layouts/AdminLayout.vue
git commit -m "fix: UserLayout 路由守卫随组件注销 + 双布局登出清通知角标(阶段六 minor ③④)"
```

### Task 3: NOTIFICATION_TABS 死代码清理(spec 2.1-⑤)

**Files:**
- Modify: `frontend/src/utils/notificationMeta.js`(删除行 4-9 的 `NOTIFICATION_TABS` 导出,保留 TYPE_LABELS 与 `typeLabelOf`)
- Modify: `frontend/src/utils/notificationMeta.test.js`(删除行 13-16 的 TABS 断言,保留 `typeLabelOf` 断言)

已核实仅测试文件引用 `NOTIFICATION_TABS`(NotificationsView 只用 `typeLabelOf`)。

- [ ] **Step 1: 删导出与对应测试断言**

- [ ] **Step 2: 回归**

Run: `cd frontend && npm test`
Expected: 全绿(TABS 相关断言已移除)

- [ ] **Step 3: Commit**

```bash
git add frontend/src/utils/notificationMeta.js frontend/src/utils/notificationMeta.test.js
git commit -m "refactor: 清理 NOTIFICATION_TABS 死代码(阶段六 minor ⑤)"
```

### Task 4: UserManage 手机号 11 位前置校验(spec 2.1-⑥)

**Files:**
- Modify: `frontend/src/views/admin/UserManage.vue`(行 120-123 的 `reload()`)

- [ ] **Step 1: reload 前置校验**

`reload()` 顶部:`if (filters.phone && !/^1\d{10}$/.test(filters.phone)) { ElMessage.warning('手机号需为 11 位数字'); return }`(输入框已 `v-model.trim`;11 位且 1 开头,与注册契约一致)。

- [ ] **Step 2: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 3: Commit**

```bash
git add frontend/src/views/admin/UserManage.vue
git commit -m "fix: UserManage 手机号 11 位前置校验,非法输入不发请求(阶段六 minor ⑥)"
```

### Task 5: ReportReasonPicker 失败重试(spec 2.1-⑧)

**Files:**
- Modify: `frontend/src/components/ReportReasonPicker.vue`

- [ ] **Step 1: 加失败态与重试**

照 CommentList.vue 行 5-9 的模式:
1. 新增 `const loadFailed = ref(false)`;`load()` 函数封装:`loading/loadFailed` 置位 + try/catch 调 `getReportReasons()`;
2. 模板:`v-if="loadFailed"` 分支渲染 `<el-button class="tap-target" text type="primary" @click="load">加载失败，点击重试</el-button>`(附 `comment-failed` 同款居中样式),理由按钮列表放 `v-else` 分支;`onMounted(load)`。

- [ ] **Step 2: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 3: 走查留证**

mock 模式进详情页开举报弹窗:正常出理由;DevTools 断网后打开 → 显示重试按钮 → 恢复后点击重试出理由。记录到走查文档。

- [ ] **Step 4: Commit**

```bash
git add frontend/src/components/ReportReasonPicker.vue
git commit -m "fix: ReportReasonPicker 加载失败可重试(阶段六 minor ⑧)"
```

### Task 6: CRISIS_TEXT 改用后端 helpText + mock 对齐(spec 2.1-⑨)

**Files:**
- Modify: `frontend/src/components/ReportDialog.vue`
- Modify: `frontend/src/mock/adapter.js`(行 438-440:`data.helpText` 对齐真实后端)
- Test: `frontend/src/mock/adapter.test.js`(加 self_harm 响应断言)

**Interfaces:**
- Consumes: `POST /reports` 响应 `data.helpText`(string|null,后端 ReportSubmitResponse.helpText);`data.crisisIntervention`(boolean)。

- [ ] **Step 1: 写失败测试(mock 契约)

在 `frontend/src/mock/adapter.test.js` 的 describe 内追加用例(沿用 `call` helper):

```js
it('self_harm 举报返回 crisisIntervention + helpText(契约 3.6.2,阶段六 minor ⑨)', async () => {
  const res = await call('post', '/reports', { data: { targetType: 'post', targetId: 1, reasonCode: 'self_harm' }, headers: AUTH })
  expect(res.code).toBe(0)
  expect(res.data.crisisIntervention).toBe(true)
  expect(typeof res.data.helpText).toBe('string')
  expect(res.data.helpText.length).toBeGreaterThan(0)
})
```

- [ ] **Step 2: 跑测试确认失败**

Run: `cd frontend && npx vitest run src/mock/adapter.test.js`
Expected: FAIL(mock 未返回 helpText)

- [ ] **Step 3: mock 补 helpText**

`frontend/src/mock/adapter.js` 行 439 处,`data.crisisIntervention = true` 同行加 `data.helpText = '如果你或身边的人正面临心理危机，可拨打全国心理援助热线 12356，或联系学校心理中心。我们不会限制这条内容，只希望你能得到帮助。'`(与前端兜底文案一致,保演示一致性)。

- [ ] **Step 4: 跑测试确认通过**

Run: `cd frontend && npx vitest run src/mock/adapter.test.js`
Expected: PASS

- [ ] **Step 5: ReportDialog 用响应 helpText**

1. `const crisisText = ref(CRISIS_TEXT)`(CRISIS_TEXT 常量保留为兜底);
2. `submit()` 中 `res.crisisIntervention` 分支:`crisisText.value = res.helpText || CRISIS_TEXT`(热线以服务端为准);
3. 模板两处 `{{ CRISIS_TEXT }}`(行 13、31)改 `{{ crisisText }}`。

- [ ] **Step 6: 全量回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 7: Commit**

```bash
git add frontend/src/components/ReportDialog.vue frontend/src/mock/adapter.js frontend/src/mock/adapter.test.js
git commit -m "fix: 危机文案改用后端 helpText,前端保留兜底;mock 对齐契约(阶段六 minor ⑨)"
```

### Task 7: PostCard 图片懒加载 + CommentList tap-target 复核(spec 2.1-①②)

**Files:**
- Modify: `frontend/src/components/PostCard.vue`(行 16 的 img)
- 不改: `frontend/src/components/CommentList.vue`(仅复核留证)

- [ ] **Step 1: PostCard 加懒加载**

行 16 的 `<img>` 加 `loading="lazy"` 属性(首页信息流图片懒加载)。

- [ ] **Step 2: CommentList 复核(①已满足)

`grep -n "tap-target" frontend/src/components/CommentList.vue`:`.reply-btn`(行 24)与 `.more-btn`(行 36)已带 `tap-target`(min 44×44,main.css:37-40)——复核通过,不需改码;结论写入走查文档 deferred minors 收口表。

- [ ] **Step 3: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 4: Commit**

```bash
git add frontend/src/components/PostCard.vue
git commit -m "fix: PostCard 图片懒加载(阶段六 minor ②;①复核已满足,留证)"
```

### Task 8: AuditDetail 渲染 emotionTag(阶段四顺手 1)

**Files:**
- Modify: `frontend/src/views/admin/AuditDetail.vue`

**Interfaces:**
- Consumes: 详情响应扁平字段 `emotionTag`(AuditTaskDetailResponse extends AuditPostVO,真实后端已返回;mock 已返回,adapter.js:337);`labelOf(emotionTags, code)` 来自 `@/stores/dict`(PostDetail.vue:92 同款用法)。

- [ ] **Step 1: 渲染情绪标签**

照 PostDetail.vue 行 26 的模式:card-head 里 displayName 之后加
`<el-tag v-if="emotionLabel" size="small" round class="emotion-tag">{{ emotionLabel }}</el-tag>`;
script 中 `import { emotionTags, labelOf } from '@/stores/dict'` + computed:`labelOf(emotionTags, detail.value?.emotionTag)`,为 `'none'` 时返回 `''`(PostDetail 行 109-113 同语义);样式补 `.emotion-tag`(PostDetail 行 213-218 同款)。

- [ ] **Step 2: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 3: Commit**

```bash
git add frontend/src/views/admin/AuditDetail.vue
git commit -m "fix: AuditDetail 渲染情绪标签 emotionTag(阶段四 deferred 收口)"
```

### Task 9: WordManage enabled 筛选(阶段四顺手 2)

**Files:**
- Modify: `frontend/src/views/admin/WordManage.vue`(toolbar、filters、load)
- Test: `frontend/src/mock/adapter.test.js`(enabled 过滤断言)

**Interfaces:**
- Consumes: `GET /words?enabled=true|false`(WordService.java:35 已支持;mock adapter.js:362 已支持,字符串比较语义)。

- [ ] **Step 1: 写失败测试(mock enabled 过滤)

adapter.test.js 追加:

```js
// 注意:mock 词库 4 条全是 enabled=true(db.js:106-111),直接查 enabled=false 会空转断言;
// 改为经接口关闭一条 → 验证命中 → 复原,真正钉住过滤语义
it('GET /words 支持 enabled 筛选(阶段四 deferred 收口)', async () => {
  const before = await call('get', '/words', { params: { page: 1, size: 100 }, headers: AUTH })
  const target = before.data.list.find((w) => w.enabled)
  await call('put', `/words/${target.wordId}`, { data: { enabled: false }, headers: AUTH })
  const off = await call('get', '/words', { params: { enabled: false, page: 1, size: 100 }, headers: AUTH })
  expect(off.data.list.length).toBeGreaterThan(0)
  expect(off.data.list.every((w) => w.enabled === false)).toBe(true)
  expect(off.data.list.some((w) => w.wordId === target.wordId)).toBe(true)
  await call('put', `/words/${target.wordId}`, { data: { enabled: true }, headers: AUTH }) // 复原,防污染其他用例
  const restored = await call('get', '/words', { params: { enabled: false, page: 1, size: 100 }, headers: AUTH })
  expect(restored.data.list.length).toBe(0)
})
```

- [ ] **Step 2: 跑测试确认通过(注意:mock 已支持,应直接 PASS;若 FAIL 则按失败输出修 mock,再重跑)**

Run: `cd frontend && npx vitest run src/mock/adapter.test.js`
Expected: PASS(mock 过滤已存在,此为留证测试)

- [ ] **Step 3: WordManage 加启用筛选**

1. `filters` 加 `enabled: ''`;
2. toolbar 的 action 下拉之后加 `<el-select v-model="filters.enabled" class="toolbar-item" style="width: 110px" @change="reload">`,选项 `value="" label="全部状态"`、`value="true" label="启用"`、`value="false" label="停用"`;
3. `load()` 的参数对象加 `enabled: filters.enabled === '' ? undefined : filters.enabled === 'true'`。

- [ ] **Step 4: 全量回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 5: Commit**

```bash
git add frontend/src/views/admin/WordManage.vue frontend/src/mock/adapter.test.js
git commit -m "feat: WordManage 启用状态筛选(阶段四 deferred 收口)+ mock 过滤留证测试"
```

### Task 10: 移动端适配修补(spec 2.2)

**Files:**
- Modify: `frontend/src/assets/main.css`(弹窗宽度 + 分页换行全局规则)
- Modify: `frontend/src/layouts/AdminLayout.vue`(≤900px 纵向布局 + 横向菜单条 + admin-content 内边距)
- Modify: `frontend/src/views/admin/WordManage.vue`(toolbar `flex-wrap: wrap`;已知遗漏)
- 其余:走查发现为准,修补点记入走查文档。

- [ ] **Step 1: main.css 全局移动端规则**

1. 弹窗:`@media (max-width: 600px) { .el-dialog { --el-dialog-width: 92% !important; } }`——覆盖 ReportDialog/UserManage/WordManage 的 440px 与 OperationLog 的 640px(EP 以行内 `--el-dialog-width` 定宽,须 `!important`);
2. 分页:`@media (max-width: 600px) { .el-pagination { flex-wrap: wrap; justify-content: center; row-gap: 8px; padding: 0; } }`——管理端三处 `layout="total, prev, pager, next, sizes"` 窄屏换行。

- [ ] **Step 2: AdminLayout 窄屏纵向布局**

`@media (max-width: 900px)`:`.admin-layout { flex-direction: column; }`;`.admin-aside { width: 100%; border-right: none; border-bottom: 1px solid var(--border); }`;`.admin-menu { display: flex; overflow-x: auto; }`(菜单横向滚动条,复用 UserLayout 侧栏折叠为顶条的同款思路,纯 CSS);`.admin-content { padding: 12px; }`。此为 spec 2.2「管理端表格容器窄屏处理」的实现选择(200px 固定侧栏在 375px 下只剩 175px 内容区,不可用),在走查文档记为 builder call。

- [ ] **Step 3: WordManage toolbar 补 flex-wrap**

`.toolbar` 加 `flex-wrap: wrap`(行 238-242,现为 `display: flex; gap: 10px`,三个下拉+输入+按钮在 375px 必溢出)。

- [ ] **Step 4: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 5: 375px 全站走查(DevTools 375×667,mock 模式)**

逐路由核对清单并记录(含用户端全部页面 + 管理端 9 页):①无横向溢出(`document.documentElement.scrollWidth <= 375`);②交互元素触控区 ≥44px(缺 `tap-target` 处补齐);③弹窗 92% 宽;④分页换行;⑤发布页/详情页/设置页窄屏间距可用(`.content` 12px 边距基线,卡内 padding 必要时 ≤600px 收敛为 16px);⑥顶栏搜索+头像+铃铛不挤。发现的问题当场修(样式为主),修复点逐一记入走查文档。

- [ ] **Step 6: Commit(含 Step 5 的所有修补)**

```bash
git add frontend/src/assets/main.css frontend/src/layouts/AdminLayout.vue frontend/src/views/admin/WordManage.vue
git commit -m "fix: 移动端适配收口——弹窗 92% 宽/分页换行/管理端窄屏纵向布局(阶段六 2.2)"
```

### Task 11: 空状态与加载态复核补漏(spec 2.3)

**Files:**
- 走查发现为准,修补点记入走查文档;预期多为零改动(EmptyState 已全覆盖,本轮只复核留证)。

- [ ] **Step 1: 全页复核(mock 模式走查)

逐页核对三项并记录表格:列表空态(EmptyState 或 el-table 自带空文案)、>300ms 操作 loading(提交/加载按钮 `:loading`)、失败重试(加载失败入口)。页面清单:Home、PostDetail(含 CommentList)、Publish、Profile、MyPosts、MyComments、MyFavorites、NotificationsView、Settings、MyReports、AuditQueue、AuditDetail、WordManage、UserManage、SchoolManage、OperationLog、AiConfig、AiLabels、ParamConfig。

- [ ] **Step 2: 修补遗漏项**

按 Step 1 发现修补(照 CommentList 失败重试、AiLabels feed.error 重试的既有模式),并复跑走查确认。

- [ ] **Step 3: 回归 + 构建**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿 + 构建成功

- [ ] **Step 4: Commit(若有修补;若零改动则只出文档不提交)**

```bash
git add frontend/src
git commit -m "fix: 空状态/加载态复核补漏(阶段六 2.3)"
```

### Task 12: 离线演示验证三场景(spec 2.4)

**Files:**
- Create: `frontend/docs/2026-11-12-离线演示验证记录.md`

- [ ] **Step 1: 场景 A 断网——静态检查 + 留证**

`grep -rn "https\?://" frontend/src frontend/index.html`,确认命中仅 `127.0.0.1`/`localhost`(vite 代理);index.html 无任何外链;字体为系统字体栈(main.css:12);EP 样式全部 node_modules 打包。`npm run build` 后对 `frontend/dist/assets/*` 重复 grep,记录「零外部资源」结论与断网等价性说明(全链路 localhost;mock 模式零后端全离线可用)。

- [ ] **Step 2: 场景 B 停 Redis——实测或如实记录**

本机服务名 `Redis`(Windows)。启动后端(backend worktree/分支方式照阶段五记录),`curl http://127.0.0.1:8080/api/v1/health` 留 UP 快照 → `Stop-Service Redis`(无停服权限则按 spec 如实记录 + 给出演练步骤,跳过实测)→ health 确认 `data.redis.status == "DOWN"` → 真实模式走 发帖/审核/举报/通知 全流程 → `Start-Service Redis` 恢复 + health 复 UP。全部输出截图/粘贴记录。

- [ ] **Step 3: 场景 C 关 AI——实测**

管理员登 AI 配置页,`auditEnabled` 与 `replyEnabled` 双关并保存 → 真实模式走 发帖/详情/审核/举报 全流程(应全正常) → 恢复双开并保存 → 记录每步结果。

- [ ] **Step 4: 成文**

`frontend/docs/2026-11-12-离线演示验证记录.md`:三场景的步骤、命令、实测输出、结论,附「答辩现场演练脚本」(场景顺序、所需命令、预期现象),按 spec §2.4 格式。

- [ ] **Step 5: Commit**

```bash
git add frontend/docs/2026-11-12-离线演示验证记录.md
git commit -m "docs: 离线演示验证三场景实测记录(断网/停 Redis/关 AI)"
```

### Task 13: 收尾验收与推送(spec §4)

**Files:**
- Create: `frontend/docs/2026-11-12-阶段六走查与修补记录.md`(Task 2/5/7/10/11 的走查结论汇总:deferred minors 收口表 9+2、移动端走查清单+修复记录、空态/加载态复核表)

- [ ] **Step 1: 成文走查文档**

汇总本计划各任务 Step 中留证的走查结论,deferred minors 收口表逐项标注「已修/已满足/维持演示层」与依据。

- [ ] **Step 2: 全量验收命令**

Run: `cd frontend && npm test && npm run build`
Expected: 全绿(基线 + parseScore 4 + adapter 2 等)、构建成功

- [ ] **Step 3: dist 零 mock 标识检查**

Run: `grep -rl "mockAdapter" frontend/dist/ ; echo "检查完成"`
Expected: 「检查完成」之前无任何文件路径输出 = 默认构建不含 mock(mock 仅在 `VITE_USE_MOCK=true` 显式构建时打包)

- [ ] **Step 4: 提交 + 推送 frontend 分支**

```bash
git add frontend/docs/2026-11-12-阶段六走查与修补记录.md docs/superpowers/plans/2026-11-12-phase6-frontend-polish.md
git commit -m "docs: 阶段六走查与修补记录 + 实施计划"
git push origin frontend
```

- [ ] **Step 5: 复核整体 git status**

确认:全部修改已提交(工作区干净)、`git log` 与各任务 commit 一一对应、远端 frontend 分支已更新。
