# 阶段六前端实施设计(Spec)

> 日期:2026-11-12 · 依据:《开发流程文档.md》阶段六前端任务表、NFR-U-002/003/005
> 分支:`frontend` · 状态:范围已与牢大确认(「阶段六继续做」;约束:不动后端代码)

## 1. 目标

把"能跑的代码"打磨成"能交付的成果":全站移动端适配收口、空状态/加载态补全、三种故障场景离线演示验证,并**收口阶段三/四/五终审记账延后的全部 deferred minors**(共 6+7 项)。

## 2. 范围

### 2.1 Deferred minors 收口(打磨阶段的正当时机)

| 来源 | 项 |
|---|---|
| 阶段三终审(2 项待收) | ① CommentList「回复/展开更多」触控区补 `tap-target`(NFR-U-002);② PostCard 图片 lazy loading |
| 阶段五终审(7 项) | ③ UserLayout `router.afterEach` 注销(防钩子累加);④ 登出清通知 store(角标残留);⑤ NOTIFICATION_TABS 死代码清理;⑥ UserManage 手机号 11 位前置校验;⑦ AiLabels 分数输入 NaN 校验(抽 `parseScore` 纯函数,TDD);⑧ ReportReasonPicker 失败重试;⑨ CRISIS_TEXT 改用后端 `helpText`(热线以服务端为准,前端保留兜底) |

阶段四终审的 6 项 deferred minors 涉及 mock 语义/UI 增强(emotionTag 渲染、enabled 筛选、热更新自动测试),其中「AuditDetail 渲染 emotionTag」「WordManage enabled 筛选」顺手收口,其余 mock 语义类维持演示层定位不变。

### 2.2 移动端适配(375px 起,NFR-U-002/003)

- 全局走查:交互元素触控区 ≥44px(`tap-target` 覆盖检查,补 2.1-①);375px 下无横向溢出。
- 针对性修补:管理端表格容器窄屏处理(admin-content 内边距、el-table 自带横向滚动确认)、发布页/详情页/设置页窄屏间距、举报弹窗与处置弹窗窄屏宽度(440px → 手机端 92% 宽)、分页组件窄屏换行。
- 产出:走查清单 + 修复记录(样式为主,零新增依赖)。

### 2.3 空状态与加载态补全(NFR-U-005)

- 走查全部页面:列表空态(EmptyState ✓ 已全覆盖,复核)、>300ms 操作 loading(复核提交/加载按钮)、失败重试(复核)。
- 修补遗漏项(走查发现为准)。

### 2.4 离线演示验证(三种故障场景)

- **场景 A 断网**:验证前端**零外部资源依赖**(index.html/样式/字体/图片全本地)——静态检查 + 记录;断网等价性说明(全链路仅 localhost)。
- **场景 B 停 Redis**:查 Redis 服务名 → 停服务 → 后端 health 显示 Redis DOWN 且**全流程可用**(发帖/审核/举报/通知)→ 恢复服务;若无停服权限则如实记录并给出演练步骤。
- **场景 C 关 AI**:PUT /ai/config 双开关关闭 → 发帖/详情/审核/举报全流程正常 → 恢复。
- 产物:`frontend/docs/2026-11-12-离线演示验证记录.md`(含演练脚本步骤,供答辩现场使用)。

## 3. 关键决策

- 全部修改仅限 `frontend/` 与文档;**不修改任何后端代码**;运行后端仅用于验证。
- TDD 面:`parseScore`(NaN 防御)纯函数;其余为组件/样式级修改,按已确认口径以 build + 走查 + 实测记录验证。
- 阶段四 mock 语义类 deferred minors(3 项)维持演示层定位,不在本阶段扩大 mock 保真度。

## 4. 验收

- vitest 全绿、build 通过、dist 零 mock 标识
- 走查清单与修补记录成文;离线演示验证三种场景实测记录成文
- 全部修改提交并推送 frontend 分支
