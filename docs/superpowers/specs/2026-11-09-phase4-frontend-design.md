# 阶段四前端实施设计(Spec)

> 日期:2026-11-09 · 依据:《开发流程文档.md》阶段四前端任务表、《接口文档.md》3.8.1-3.8.4 / 3.9.1-3.9.5 / 3.11.3(2026-11-07 更新版)
> 分支:`frontend` · 状态:设计已与牢大确认(「启动」= 批准)

## 1. 目标

完成管理端审核闭环的前端侧:审核队列 → 处置 → 敏感词管理 → 操作日志,达成文档阶段四验收(审核端零身份泄露、理由必选、词库热更新闭环演示)。

## 2. 范围(文档阶段四前端 5 项,严格不越界)

| # | 任务 | 产出 |
|---|------|------|
| 1 | api 层(测试先行) | 新建 `api/audit.js`、`api/word.js`、`api/admin.js` |
| 2 | 可测纯函数 | 新建 `utils/auditUtils.js`、`utils/wordRules.js` |
| 3 | mock 扩展 + 词库联动 | 改 `src/mock/`(audit/words/logs 路由 + 发帖检测改读 mock 词库) |
| 4 | 四个管理端页面 | 重写 `views/admin/AuditQueue.vue`、`AuditDetail.vue`、`WordManage.vue`、`OperationLog.vue` |
| 5 | 真实联调 + 文档 + 推送 | 审核全流程实测、修改记录、验证记录 |

**明确不做**:用户管理/参数配置/AI 配置页(阶段五);审核任务领取/释放(文档 P1)。

## 3. 关键设计决策

### 3.1 契约要点(已逐条核对当前文档)

- 3.8.1 队列:`GET /audit/tasks`(status/source/priority 筛选 + 游标分页);出参 `taskId/targetType/targetId/source/priority/machineScore/anonymousIdentityId/displayName/contentPreview/imageCount/reportCount/reportReasons/deadlineAt/createdAt` —— **无 userId**(零身份泄露,前端绝不渲染真实身份)。
- 3.8.2 详情:完整内容 + images + `aiLabel`(标「仅供参考」)+ `reports`(无 reporterId)+ `previousViolations`(次数)。
- 3.8.3 处置:`POST /audit/tasks/{id}/handle`,`result ∈ pass/limit/block/ban`、`reasonCode` 必填、`result=ban` 时 `banDays` 条件必填(0=永久);`20006` = 已被其他审核员处理(乐观锁)。
- 3.8.4 理由模板:`GET /audit/reasons` 9 条,`pointing`(点名挂人)显式存在。
- 3.9.x 词库:**普通分页**(page/size,默认 1/20);写操作返回 `reloaded/reloadCostMs`;regex 后端试编译;3.9.5 测试返回 **`normalizedText`** + matches + finalAction + costMs(只读)。
- 3.11.3 日志:普通分页;筛选 operatorId/action/targetType/targetId/startTime/endTime;快照为**变更字段**的 JSON(不含全文)。

### 3.2 mock 闭环升级(演示"热更新"的核心)

- mock 发帖/评论的敏感词检测**不再硬编码**,改为读 mock 词库(match 逻辑抽出 `matchWords(content, words)` 纯函数,测试先行):管理页增删改词条 → 发布行为立即变化。
- mock 补齐路由:`/audit/tasks`(+筛选/游标)、`/audit/tasks/{id}`、`/audit/tasks/{id}/handle`(done 后再处置 → 20006)、`/audit/reasons`、`/words` CRUD + `/words/test`、`/admin/operation-logs`。
- mock 数据:3 条审核任务(urgent 超时样例 + report 合并样例 + ai 分数样例)、9 条理由、词库(与 seed 同款词)、日志快照样例。

### 3.3 可测纯函数(TDD 对象)

- `utils/auditUtils.js`:`priorityMeta(priority)`(四档标签+色);`isDeadlinePassed(deadlineAt, now)`;`buildHandleRequest({result, reasonCode, reasonDetail, banDays})`(仅 `ban` 携带 `banDays`,其余不带)。
- `utils/wordRules.js`:`validateWordForm({word, matchType, category, action})`(word 必填≤128、三枚举合法)。

### 3.4 页面形态

全部「表格+弹窗」最简形态 + 主题变量;四个路由阶段一已注册。队列/词库/日志分页复用既有模式(队列用 useCursorList,词库/日志用普通分页 el-pagination)。处置成功后回队列并提示;`20006` 直读后端 message。

## 4. 验收标准(文档阶段四)

- 审核队列 urgent 排最前(后端 FIELD() 排序,前端按序渲染 + 色标);deadlineAt 超时高亮
- 处置:理由模板必选;ban 必填天数;重复处置 20006 提示;处置后任务消失、作者收到通知
- 词库:增删改查 + 筛选 + 分页;新增拦截词后**发帖立即 pending**(热更新,真实后端 reload 即时生效);正则测试区展示 normalizedText
- 操作日志:筛选 + 前后快照对比;**只读**(无删除入口)
- 审核端零身份泄露:页面渲染字段扫描不含 userId/phone
- vitest 全绿、build 通过;生产构建不含 mock

## 5. 边界(不做)

- 用户管理/参数配置/AI 配置(阶段五);通知中心/举报(阶段五);审核任务领取/释放(P1);快照 diff 高亮算法(并排展示即可)。
