# 阶段五前端实施设计(Spec)

> 日期:2026-11-09 · 依据:《开发流程文档.md》阶段五前端任务表 + D40-D41 内部拆分、《接口文档.md》3.6 / 3.7 / 3.10 / 3.11.1-3.11.5
> 分支:`frontend` · 状态:设计已与牢大确认(「开始弄」= 批准)

## 1. 目标

补齐 AI 增强能力与治理配套的前端:举报闭环、通知中心(含角标)、AI 回复标识组件、AI 配置、用户管理、参数配置、AI 识别结果页。达成文档阶段五验收(AI 标识法定义务、举报合并、通知聚合、管理端处置留痕)。

## 2. 范围(11 个交付物)

| # | 交付物 | 契约 |
|---|--------|------|
| 1 | api 层:`report.js`、`notification.js`、`ai.js`、`admin.js` 扩展(users/status/params) | 3.6 / 3.7 / 3.10 / 3.11 |
| 2 | 纯函数:`notificationMeta`、`aiConfigRules`、`paramRules` | 3.7 类型 / 3.10.4 约束 / 3.11.5 约束 |
| 3 | mock 扩展:举报/通知/AI/用户/参数路由 + 数据 | 契约同构 |
| 4 | `ReportReasonPicker` + `ReportDialog` + `ImageUpload` 加 `max` prop + PostDetail 举报接通 | 3.6.1 / 3.6.2 |
| 5 | `MyReports.vue`、`NotificationsView.vue` + `stores/notification.js` 接入 + UserLayout 铃铛角标 | 3.6.3 / 3.7.x |
| 6 | ⭐ `AiReplyBubble.vue`(PostDetail 内联块替换)+ `AiConfig.vue` + `AiLabels.vue`(审核员) | 3.10.x |
| 7 | `UserManage.vue` + `ParamConfig.vue` | 3.11.1-3.11.2 / 3.11.4-3.11.5 |
| 8 | 验证 + 文档 + 推送 | — |

## 3. 关键设计决策

1. **AI 标识法定义务**:`AiReplyBubble` 渲染 `aiDisclosureText`(空值兜底「本回复由 AI 生成」),PostDetail 原内联块替换。
2. **举报高危视觉**:理由用 `priorityMeta`(复用阶段四)上色;`self_harm` 弹窗内展示危机干预提示与心理援助资源;提交后 `crisisIntervention=true` → 特殊提示(内容不受限)。`evidenceUrls` ≤3 张(ImageUpload 加 `max` prop)。
3. **通知角标**:store 增加 `fetchUnread`/`decrement`;UserLayout 顶栏铃铛(ElBadge),路由切换时校准;一键已读用 `updatedCount` 提示,本地清零(契约 3.7.2 乐观更新口径)。
4. **参数页保存**:`buildParamsPayload(form, initial)` 只提交**与初始快照不同**的字段(部分更新语义);保存前二次确认(文档强制)。AI 配置页全量提交(字段少且无引用一致性风险)。
5. **AI 真实调用边界**:worktree 无 `application-local.yml`(Key 不入仓库)→ 真实 AI 生成无法验证;联调验证「AI 开关关闭/未配 Key 时核心功能正常」降级路径,如实记录(5.7 降级矩阵口径)。
6. **mock**:通知预置聚合样例(「5 人赞了你的树洞」)+ 点赞触发新通知(演示未读数变化);用户列表含不同状态样例;参数/AI 配置可改可读;举报合并与重复 20004 语义。
7. 路由新增:`/notifications`、`/my-reports`(用户端 requiresAuth);`/admin/ai-labels`(auditor+admin)。

## 4. 验收标准(文档阶段五)

- AI 回复 100% 带标识(`aiDisclosureText` 不可省略,法定义务)
- 举报:理由来自接口、高危视觉提示、同内容合并、同一人重复 20004、`self_harm` 危机干预不限制内容、我的举报含处理结论
- 通知:聚合通知展示、未读角标与列表一致、单条/全部已读、越权防护(后端)
- AI 配置:开关/阈值/模板编辑 + 校验;关闭 AI 后发帖/详情正常
- 用户管理:手机号脱敏、禁言/封禁/解禁(天数+理由+二次确认)、处置管理员被拒提示
- 参数配置:defaultTtl∈ttlOptions、限流 1-1000、保存二次确认
- vitest 全绿、build 通过、生产构建不含 mock

## 5. 边界(不做)

- 申诉通道、审核任务领取/释放(P1);通知公告;AI 情绪标签推断页面(仅展示字段);后端代码与计划文件。
