# backend 目录索引

> 本文件是后端编码的**施工图 + 进度清单**。阶段一与阶段二的骨架已全部实现，
> 其余模块按本表逐个实现即可（当前为 0 字节占位文件的，状态列为 ⬜）。
> 配套文档：《项目结构文档.md》（职责边界与命名规范）、《接口文档.md》（接口契约）、《数据库设计.md》（表结构）。
>
> **阅读约定**：表中用**短类名**书写（如 `AuthService`），实际文件为 `AuthService.java`。
> 当前共 **226 个文件**（main/java **191** · main/resources **7** · test/java **28**）。
> ⚠️ 本行数字会随开发变化，**以目录实际统计为准**（上一版写 179/163/9，已过时）。

---

## 一、依赖与配置（已就绪，无需改动）

| 文件 | 说明 | 状态 |
|---|---|---|
| `pom.xml` | 依赖清单（父工程 Boot 3.2.5，三个依赖需显式版本） | ✅ 已写 |
| `src/main/resources/application.yml` | 公共配置（端口 8080、上下文 `/api/v1`、业务参数） | ✅ 已写 |
| `src/main/resources/application-dev.yml` | 开发环境（MySQL/Redis 连接、SQL 自动初始化） | ✅ 已写 |
| `src/main/resources/application-local.yml.example` | AI Key 与 JWT 密钥模板（复制为 `application-local.yml` 使用，不入库） | ✅ 已写 |

---

## 二、启动类与通用层 `common/`

> **职责边界（《项目结构文档.md》2.2）：`common/` 禁止 import 任何业务包**（entity / dto / service）。

| 文件 | 职责 | 关联需求 | 状态 |
|---|---|---|---|
| `TreeHoleApplication.java` | 启动类（`@SpringBootApplication` + `@EnableScheduling` + `@EnableAsync`） | — | ⬜ |
| `common/result/Result.java` | 统一响应 `{code, message, data}` | 接口文档 1.2 | ⬜ |
| `common/result/CursorResult.java` | 游标分页 `{list, nextCursor, hasMore}`（信息流用） | 接口文档 1.1 | ⬜ |
| `common/result/PageResult.java` | 普通分页 `{list, total, page, size}`（管理端用） | 接口文档 1.1 | ⬜ |
| `common/exception/ErrorCode.java` | 错误码枚举（**18 个**：0 / 10001-10008 / 20001-20007 / 500，与接口文档 1.3 节逐条一致） | 接口文档 1.3 | ✅ |
| `common/exception/BizException.java` | 业务异常（Service 抛，Controller 不 catch） | 流程文档 4.2 | ⬜ |
| `common/exception/GlobalExceptionHandler.java` | 全局兜底（**兜底分支不返回 e.getMessage()**，防泄露内部结构） | NFR-S-002 | ⬜ |
| `common/redis/CacheKeys.java` | 缓存 key 常量（防散落） | — | ⬜ |
| `common/redis/CacheUtil.java` | 缓存读写封装（**异常静默降级**） | 流程文档 5.6 | ⬜ |
| `common/redis/RateLimiter.java` | ⭐ 频率限制（Redis INCR+EXPIRE，**降级为内存计数**） | FR-ACC-008 等 | ⬜ |
| `common/util/IpRegionUtil.java` | IP → 省份/校内校外（**仅省级，不落完整 IP**） | E-02 | ⬜ |
| `common/util/MaskUtil.java` | 手机号脱敏 `138****1234` | NFR-S-009 | ⬜ |

---

## 三、配置层 `config/`

> **职责边界：`config/` 禁止写业务逻辑。**

| 文件 | 职责 | 关联 | 状态 |
|---|---|---|---|
| `WebConfig.java` | CORS、拦截器注册、上传目录静态映射 | — | ⬜ |
| `MybatisPlusConfig.java` | 分页插件 | — | ⬜ |
| `RedisConfig.java` | RedisTemplate JSON 序列化 | — | ⬜ |
| `AsyncConfig.java` | 线程池（AI 审核 / AI 回复异步执行） | 流程文档 5.5 | ⬜ |
| `Knife4jConfig.java` | 接口文档配置（`/doc.html`） | — | ⬜ |
| `ScheduleConfig.java` | 定时任务开关（**dev 默认关闭**，避免干扰联调） | 流程文档 5.8 | ⬜ |

---

## 四、认证与鉴权 `security/`

| 文件 | 职责 | 关联 | 状态 |
|---|---|---|---|
| `JwtUtil.java` | token 签发/解析/校验（**jjwt 0.12.6 API：`parser().verifyWith()`**） | 接口文档 1.5 | ⬜ |
| `JwtAuthFilter.java` | 过滤器：解析 `Authorization` → 写入 `UserContext` | 接口文档 1.5 | ⬜ |
| `AuthInterceptor.java` | 拦截器：校验三级注解 | 接口文档 1.5 | ⬜ |
| `UserContext.java` | ThreadLocal 保存当前登录用户 | — | ⬜ |
| `CurrentUser.java` | 登录态上下文（userId + role + school） | — | ⬜ |
| `annotation/RequireLogin.java` | 登录校验（否则 `10002`） | — | ⬜ |
| `annotation/RequireAuditor.java` | 审核员校验（否则 `10003`） | — | ⬜ |
| `annotation/RequireAdmin.java` | 管理员校验（否则 `10003`） | — | ⬜ |

---

## 五、控制层 `controller/`

> **职责边界：只做参数校验 + 调 Service + 返回 `Result`。禁止写业务逻辑、禁止 try-catch。**

| 文件 | 对应接口分组 | 接口数 | 状态 |
|---|---|---|---|
| `HealthController.java` | 健康检查（验证用） | 1 | ✅ |
| `AuthController.java` | 3.1 认证与账号（注册 ✅ / 登录 ✅ / 退出 ✅ / 公约） | 3 | ✅ |
| `UserController.java` | 3.1 个人中心 ✅ / 改密 ✅ / 我的树洞 ✅ / 隐私设置 ✅ / 评论收藏 | 6 | 部分（4/6） |
| `UploadController.java` | 3.2 上传（含 EXIF 剥离） | 1 | ✅ |
| `PostController.java` | 3.4 发帖/编辑/删除/详情/列表/**搜索** + 3.5.4/3.5.5 点赞收藏 | 8 | ✅ |
| `AnonymousController.java` | ⭐ 3.3 匿名身份预览/换一个 | 2 | ✅ |
| `CommentController.java` | 3.5 评论/回复/删除 | 3 | ⬜ |
| `InteractionController.java` | 3.5 点赞/收藏（路径跨资源，无类级映射） | 2 | ⬜ |
| `ReportController.java` | 3.6 举报理由/提交/我的举报 | 3 | ⬜ |
| `NotificationController.java` | 3.7 通知列表/未读数/标记已读 | 4 | ⬜ |
| `AuditController.java` | 3.8 审核队列/详情/处置/理由模板 | 4 | ⬜ |
| `WordController.java` | 3.9 敏感词增删改查/正则测试 | 5 | ⬜ |
| `AiController.java` | 3.10 AI 配置/识别结果/误判标记（**共 4 个接口**，早期误记为 5） | 4 | ⬜ |
| `AdminController.java` | 3.11 用户管理/状态/操作日志/参数配置 | 5 | ⬜ |
| `SchoolController.java` | 3.12 ⭐ 学校列表（公开）+ 管理端增改启停 | 4 | ✅ |

---

## 六、业务层 `service/` + `service/impl/`

> **职责边界：全部业务规则在这里。禁止跨模块乱调 —— 四条硬约束见《项目结构文档.md》第四章。**

| 接口 | 实现 | 职责 | 核心难点 | 状态 |
|---|---|---|---|---|
| `AuthService` | `AuthServiceImpl` | 注册登录、**⭐ 匿名身份生成** | 贴内稳定 + 跨贴重随机 + 贴内不撞名 | ✅ |
| `UserService` | `UserServiceImpl` | 个人中心、改密、隐私设置、我的树洞 | **出参不含 phone**；改密**原密码校验先于强度校验** | ✅ |
| `UploadService` | `UploadServiceImpl` | ⭐ 图片处理 | **EXIF 剥离 + MIME 校验 + 缩略图** | ✅ |
| `CommentService` | `CommentServiceImpl` | ⭐ 评论（3.5.1 发表 + 3.5.2 列表 + 3.5.3 删除全部实现） | ⭐⭐ **层级只允许两级**（服务端强制，不能只信前端）；身份复用 `getOrCreateIdentity`（`uk_post_user` 结构保证贴内稳定）；⭐ 防跨帖串评论；评论数原子自增 | ✅ 17/17 | ⭐ 发帖（3.4.1）+ 编辑（3.4.2）+ 删除（3.4.3）+ **首页信息流（3.4.4）** + **帖子详情（3.4.5）** + **点赞（3.5.4）** + **收藏（3.5.5）** + **搜索（3.4.6）** 已实现 | 检测 → 落库（**AI 不在主链路**）。<br>⭐⭐ **四档语义**：`log`/`replace` → published，`intercept` → **code=0 + pending + 建审核任务**，`reject` → 10001 **不落库**。<br>⭐ 图片**归属校验**（`upload_record`）+ 元数据补全；TTL 只允许固定档位；限流双窗口（时/天） | ✅ 19/19 |
| `CommentService` | `CommentServiceImpl` | 评论与二级回复 | **层级只允许两级** | ⬜ |
| `InteractionService` | `InteractionServiceImpl` | 点赞收藏 | **去重键为 `user_id`**（BR-024） | ⬜ |
| `FeedService` | `FeedServiceImpl` | 首页列表与过滤链 | **四层过滤顺序不可颠倒** | ⬜ |
| `SearchService` | `SearchServiceImpl` | 关键词搜索 | ngram 全文索引，可降级 LIKE | ⬜ |
| `ReportService` | `ReportServiceImpl` | 举报提交与合并 | **合并靠唯一索引，不靠先查后插** | ⬜ |
| `NotificationService` | `NotificationServiceImpl` | 通知列表与已读 | **点赞通知必须聚合** | ⬜ |
| `AuditService` | `AuditServiceImpl` | ⭐ 审核队列与处置 | **`FIELD()` 排序** + 条件更新幂等 | ⬜ |
| `WordFilterService` | `WordFilterServiceImpl` | ⭐⭐ **全站唯一内容检测入口** | **AC 自动机 + 变体归一化 + 热更新原子替换**（`volatile` + 不可变快照）。<br>⭐ 按 `match_type` 分流：`contains` / `exact` **各一个**自动机、`regex` 预编译；<br>⭐ 坏正则**只跳过自己**（否则一个坏词条会让全站检测瘫痪）；<br>⭐ 版本号 = `词条数:最大更新时间`（**增、删、改都能触发**热更新） | ✅ **阶段三提前完成** |
| `AiAuditService` | `AiAuditServiceImpl` | ⭐ AI 内容识别 | **接口抽象 + 降级** | ⬜ |
| `AiReplyService` | `AiReplyServiceImpl` | ⭐ AI 暖心回复 | **降级 + 强制标识** | ⬜ |
| `AdminService` | `AdminServiceImpl` | 用户管理、参数配置 | 手机号脱敏；**禁止处置管理员** | ⬜ |
| `OperationLogService` | `OperationLogServiceImpl` | ⭐ 操作日志写入统一入口 | **只增不改不删** | ✅（切面阶段二提前完成） |
| `SchoolService` | `SchoolServiceImpl` | ⭐ 学校白名单（公开列表 + 管理端增删启停） | **必须拦截"停用最后一所"**；数据源唯一 | ✅ |
| `IdentityView` | —（值对象） | 匿名身份的对外视图 | **不含 userId** | ✅ |

> **共 18 个 `service/` 接口 + 17 个 `impl/`（含 `IdentityView` 值对象）+ 2 个辅助类（`UserContext` 等不在此表）= 37 个文件。**
> 已完成 6 个（`Auth` / `User` / `Upload` / `OperationLog` / `School` / `IdentityView`），其余 12 个为阶段三～五。

---

## 七、数据访问层 `mapper/`（15 张表各一个）

| 文件 | 对应表 | 状态 |
|---|---|---|
| `UserMapper.java` | `user` | ⬜ |
| `AnonymousIdentityMapper.java` | ⭐ `anonymous_identity` | ⬜ |
| `PostMapper.java` | ⭐ `post` | ⬜ |
| `PostImageMapper.java` | `post_image` | ⬜ |
| `CommentMapper.java` | `comment` | ⬜ |
| `LikeRecordMapper.java` | `like_record` | ⬜ |
| `ReportMapper.java` | `report` | ⬜ |
| `AuditTaskMapper.java` | `audit_task` | ⬜ |
| `SensitiveWordMapper.java` | `sensitive_word` | ⬜ |
| `AiLabelMapper.java` | `ai_label` | ⬜ |
| `AiReplyMapper.java` | ⭐ `ai_reply` | ⬜ |
| `NotificationMapper.java` | `notification` | ⬜ |
| `OperationLogMapper.java` | `operation_log` | ⬜ |

> 简单 CRUD 用 MyBatis-Plus 内置方法；**只有复杂 SQL 才写 `resources/mapper/PostMapper.xml`**（过滤链、搜索、计数回写）。

---

## 八、实体类 `entity/`（15 个，与 15 张表一一对应）

| 文件 | 对应表 | 备注 | 状态 |
|---|---|---|---|
| `User.java` | `user` | 含 `role` / `status` / `banUntil` | ⬜ |
| `AnonymousIdentity.java` | `anonymous_identity` | ⭐ 核心隔离表实体 | ⬜ |
| `Post.java` | `post` | ⭐ TTL 销毁核心实体 | ⬜ |
| `PostImage.java` | `post_image` | 含 `exifStripped` 标记 | ⬜ |
| `Comment.java` | `comment` | 含 `parentId`（最多两级） | ⬜ |
| `LikeRecord.java` | `like_record` | 点赞与收藏共用（`type` 区分） | ⬜ |
| `Report.java` | `report` | 含 `reasonCode` / `status` | ⬜ |
| `AuditTask.java` | `audit_task` | 含 `source` / `priority` / `result` | ⬜ |
| `SensitiveWord.java` | `sensitive_word` | 含 `category` / `action` / `matchType` | ⬜ |
| `AiLabel.java` | `ai_label` | 含 `riskScore` / `labels` / `emotionSource` | ⬜ |
| `AiReply.java` | `ai_reply` | ⭐ 含 `isAiGenerated` + `aiDisclosureText` 强制标识字段 | ⬜ |
| `Notification.java` | `notification` | 含 `type` / `isRead` | ⬜ |
| `OperationLog.java` | `operation_log` | 含 `action` / `reason` / 前后快照 | ⬜ |

> 字段名 = 表字段驼峰（`display_name` → `displayName`）。**禁止在 entity 里加业务方法**（状态判断之类放 Service）。

---

## 九、出入参 `dto/`

> **⚠️ 本目录是"用户端零身份泄露"这条硬需求的落点。写 DTO 前先问自己：这个字段是不是身份信息？**

### 9.1 入参 `dto/request/`（18 个）

| 文件 | 用于接口 | 状态 |
|---|---|---|
| `RegisterRequest.java` | 3.1.1 注册 | ✅ |
| `LoginRequest.java` | 3.1.2 登录 | ✅ |
| `ChangePasswordRequest.java` | 3.1.5 修改密码（⚠️ 强度校验在 Service 层，不在本 DTO 的 `@Pattern`） | ✅ |
| `PrivacySettingRequest.java` | **3.1.9** 隐私与通知偏好（早期误写 3.1.7，那里是"我的评论"） | ✅ |
| `CreatePostRequest.java` | 3.4.1 发布树洞 | ⬜ |
| `UpdatePostRequest.java` | 3.4.2 编辑帖子 | ⬜ |
| `CreateCommentRequest.java` | 3.5.1 发表评论 | ⬜ |
| `InteractionRequest.java` | 3.5.4 / 3.5.5 点赞与收藏（`cancel` 字段） | ⬜ |
| `ReportRequest.java` | 3.6.2 提交举报 | ⬜ |
| `AuditHandleRequest.java` | 3.8.3 处置 | ⬜ |
| `WordSaveRequest.java` | 3.9.2 / 3.9.3 敏感词新增与修改 | ⬜ |
| `WordTestRequest.java` | 3.9.5 词条匹配测试 | ⬜ |
| `AiConfigRequest.java` | 3.10.4 修改 AI 配置 | ⬜ |
| `UserStatusRequest.java` | 3.11.2 禁言/封禁/解禁 | ⬜ |
| `ParamConfigRequest.java` | 3.11.5 修改参数配置 | ⬜ |

### 9.2 出参 `dto/response/`（27 个）

| 文件 | 用于接口 | 关键约束 | 状态 |
|---|---|---|---|
| `LoginResponse.java` | 3.1.2 登录 | 含 token / userId / role / school | ⬜ |
| `UserInfoResponse.java` | 3.1.4 当前用户信息 | **phone 必须脱敏** | ⬜ |
| `PostDetailResponse.java` | 3.4.5 帖子详情 | 含 `aiReply`（内嵌 AI 标识） | ⬜ |
| `FeedItemResponse.java` | 3.4.4 首页信息流 | 含 `liked` / `favorited` 批量查询结果 | ⬜ |
| `AnonymousIdentityResponse.java` | 3.3.1 / 3.3.2 匿名身份 | 只含 `displayName` + `avatarSeed` | ⬜ |
| `CommentResponse.java` | 3.5.2 评论列表 | 二级回复内嵌 `replies` | ⬜ |
| `UploadResponse.java` | 3.2.1 上传图片 | 含 `exifStripped` | ⬜ |
| `ReportReasonResponse.java` | 3.6.1 举报理由列表 | 含默认优先级 | ⬜ |
| `ReportItemResponse.java` | 3.6.3 我的举报 | **不含被举报方处置细节** | ⬜ |
| `NotificationResponse.java` | 3.7.1 通知列表 | **不含对方身份** | ⬜ |
| `UnreadCountResponse.java` | 3.7.2 未读数量 | 仅 `unreadCount` | ⬜ |
| `AuditTaskResponse.java` | 3.8.1 审核队列 | **不含 `userId`** | ⬜ |
| **`AuditPostVO.java`** | 3.8.1 / 3.8.2 审核出参 | ⭐⭐ **只含 `anonymousIdentityId` + `displayName`，绝不含 `userId`** | ⬜ |
| `AuditTaskDetailResponse.java` | 3.8.2 任务详情 | 含 AI 结果与历史举报（**不含举报人**） | ⬜ |
| `AuditReasonResponse.java` | 3.8.4 处置理由模板 | 含 `pointing`（点名挂人）理由 | ⬜ |
| `WordResponse.java` | 3.9.1 敏感词列表 | 含 `hitCount` | ⬜ |
| `WordTestResponse.java` | 3.9.5 匹配测试 | **必含 `normalizedText`** | ⬜ |
| `AiConfigResponse.java` | 3.10.3 查询 AI 配置 | 含开关/阈值/兜底模板 | ⬜ |
| `AiLabelResponse.java` | 3.10.1 识别结果列表 | **不含 `userId`** | ⬜ |
| **`AiReplyVO.java`** | 帖子详情内嵌 | ⭐ **必含 `isAiGenerated` + `aiDisclosureText`** | ⬜ |
| `UserListItemResponse.java` | 3.11.1 用户列表 | **phone 必须脱敏** | ⬜ |
| `OperationLogResponse.java` | 3.11.3 操作日志 | 快照只含变更字段，**不含内容全文** | ⬜ |
| `ParamConfigResponse.java` | 3.11.4 参数配置查询 | 含 TTL 档位与限流阈值 | ⬜ |

---

## 十、枚举 `enums/`（13 个）

> **枚举值与《数据库设计.md》第三节必须一一对应。改枚举 = 先改文档再改代码。** 建议用 `@Getter` + 构造器存 `code` 字符串，并提供 `fromCode()` 静态方法。

| 文件 | 取值 | 状态 |
|---|---|---|
| `UserRole.java` | `user` / `auditor` / `admin` | ⬜ |
| `UserStatus.java` | `normal` / `muted` / `limited` / `banned` | ⬜ |
| `PostStatus.java` | `draft` / `pending` / `published` / `self_only` / `blocked` / `destroyed` / `deleted` | ⬜ |
| `IdentityScope.java` | `post` / `daily` | ⬜ |
| `EmotionTag.java` | `none` / `happy` / `anxious` / `sad` / `angry` / `help` / `confess` / `complain` / `thank` / `slack` | ⬜ |
| `ReportReason.java` | `abuse` / `bullying` / `porn` / `ad` / `rumor` / `politics` / `privacy` / `self_harm` / `other` | ⬜ |
| `ReportStatus.java` | `pending` / `processing` / `valid` / `invalid` / `duplicate` | ⬜ |
| `AuditSource.java` | `word` / `report` / `ai` | ⬜ |
| `AuditPriority.java` | `low` / `medium` / `high` / `urgent` | ⬜ |
| `AuditResult.java` | `pass` / `limit` / `block` / `ban` | ⬜ |
| `WordCategory.java` | `politics` / `porn` / `abuse` / `ad` / `privacy` / `self_harm` / `other` | ⬜ |
| `WordAction.java` | `log` / `replace` / `intercept` / `reject` | ⬜ |
| `NotificationType.java` | `comment` / `reply` / `like` / `favorite` / `audit` / `report` / `system` | ⬜ |

---

## 十一、敏感词引擎 `filter/`（⭐⭐ 全项目最难点）

> **职责边界：`filter/` 只做文本匹配，不查库、不写库，词库由 Service 传入。**

| 文件 | 职责 | 状态 |
|---|---|---|
| `AcAutomaton.java` | AC 自动机（Trie 树 + 失败指针 + 一次扫描多模式匹配） | ⬜ |
| `AcAutomatonBuilder.java` | 从词库构建自动机（BFS 构建失败指针） | ⬜ |
| `TextNormalizer.java` | ⭐ 变体归一化（全角→半角、去间隔符、小写、拼音） | ⬜ |
| `PinyinConverter.java` | 汉字→拼音（读 `resources/pinyin/pinyin.txt`） | ⬜ |
| `WordFilterContext.java` | 词库内存快照 + 版本号（**热更新原子替换**） | ⬜ |
| `MatchResult.java` | 匹配结果（命中词/分类/动作/位置） | ⬜ |

> **⚠️ 失败指针写错不会抛异常，只会静默漏匹配** —— 必须写单测（见第十三节），这块不许 AI 自由发挥。

---

## 十二、AI 封装 `ai/` 与定时任务 `task/`

| 文件 | 职责 | 关键要求 | 状态 |
|---|---|---|---|
| `ai/ContentAuditClient.java` | 内容识别客户端**接口** | 抽象，便于替换 | ⬜ |
| `ai/impl/HttpContentAuditClient.java` | 基于 `RestClient` 的 HTTP 实现 | 超时 5s | ⬜ |
| `ai/AiReplyClient.java` | 暖心回复客户端**接口** | 抽象，便于降级 | ⬜ |
| `ai/impl/HttpAiReplyClient.java` | 基于 `RestClient` 的 HTTP 实现 | 失败用兜底模板 | ⬜ |
| `ai/AiReplyTemplates.java` | ⭐ 兜底模板 | **保证演示不空白** | ⬜ |
| `ai/AiProperties.java` | 配置绑定（开关/阈值/超时/Key） | 不硬编码 | ⬜ |
| `task/DestroyScanTask.java` | ⭐ TTL 销毁扫描 | **条件更新 + 受影响行数判幂等** | ⬜ |
| `task/AiAuditAsyncService.java` | ⭐ AI 审核异步执行 | `@Async`，**不阻塞发帖** | ⬜ |

---

## 十三、测试 `src/test/java/`（28 个文件；已实现 18 个类共 178 项）

| 文件 | 验证什么 | 对应测试项 | 状态 |
|---|---|---|---|
| `support/TestUploadDir.java` | 测试专用上传目录（`@TestUploadDir` 注解） | — | ✅ |
| `support/ExifJpegBuilder.java` + `ExifJpegBuilderTest.java` | ⭐ 手工组装带 GPS 的 JPEG，并**先证明测试图真含 GPS**（否则剥离测试是假测试） | `T-ANON-030` | ✅ 3/3 |
| `ai/DeepSeekProbeTest.java` | AI 服务调通 + 配置自检（含"源码不得硬编码 Key"断言） | — | ✅ 4/4 |
| `dto/request/RegisterRequestValidationTest.java` | 注册请求注解校验（密码边界 8/20） | — | ✅ 5/5 |
| `controller/RegisterApiTest.java` | 注册端到端（`agreed` 必须 true / 手机号唯一 / 即返 token） | — | ✅ 9/9 |
| `controller/LoginApiTest.java` | ⭐ 防账号枚举 + 失败锁定 | `FR-ACC-008` | ✅ 11/11 |
| `controller/LogoutApiTest.java` | ⭐ 黑名单摘要（SHA-256）+ TTL + 会话独立（jti） | — | ✅ 11/11 |
| `controller/UserMeApiTest.java` | `/user/me` 脱敏 + 三类计数口径 | `NFR-S-009` | ✅ 11/11 |
| `controller/ChangePasswordApiTest.java` | 改密：新旧密码行为互换 + ⭐ **原密码错误优先于强度校验** | — | ✅ 14/14 |
| `controller/PrivacyApiTest.java` | ⭐ 审核通知不可关（数据模型层）+ 部分更新语义 | `FR-NOTI-005` | ✅ 15/15 |
| `controller/MyPostsApiTest.java` | 我的树洞：计数与列表一致 + 全状态可见 + 游标分页 | — | ✅ 11/11 |
| `controller/AnonymousApiTest.java` | 匿名身份 HTTP 层：候选不落库 / exclude / 限流 | `T-ANON-001/002/003` | ✅ 13/13 |
| `controller/UploadApiTest.java` | ⭐⭐ **EXIF 剥离（读回落盘文件验证）** + MIME 伪造 + 服务端命名（**取代原 `service/UploadExifTest`**） | `T-ANON-030/032` | ✅ 13/13 |
| `controller/SchoolApiTest.java` | 学校列表：匿名可访问 + `id` 即 `school` 表主键 | — | ✅ 9/9 |
| `controller/SchoolAdminApiTest.java` | 学校管理端：权限 / trim 判重 / **停用最后一所被拒** / 操作日志 | — | ✅ 13/13 |
| `service/impl/SchoolServiceImplBoundaryTest.java` | 学校列表边界（Mockito 伪造 Mapper） | — | ✅ 7/7 |
| `service/AnonymousIdentityTest.java` | ⭐ 贴内稳定 + 跨贴重随机 + 贴内不撞名 | `T-ANON-001/002/003` | ✅ 14/14 |
| `mapper/DataLayerTest.java` | 数据层映射 + 唯一索引 + 逻辑删除 | — | ✅ 14/14 |
| `mapper/LogicDeleteTest.java` | ⭐ 逻辑删除自动过滤 | — | ✅ 1/1 |
| `filter/AcAutomatonTest.java` | ⭐ 多模式命中 + **失败指针正确性** + 边界 | — | ⬜ **0 字节占位** |
| `filter/TextNormalizerTest.java` | ⭐ 全角/间隔符/大小写/拼音归一化 | `T-WORD-002/003` | ⬜ **0 字节占位** |
| `filter/WordFilterPerfTest.java` | ⭐ **性能对比实验（论文数据来源）** | `T-WORD-008` | ⬜ **0 字节占位** |
| `service/NoIdentityLeakTest.java` | ⭐⭐ **用户端接口零身份字段断言（最重要）** | `T-ANON-010/011` | ⬜ **0 字节占位** |
| `service/LikeDedupTest.java` | ⭐ 换匿名身份后仍不能重复点赞 | `T-INT-002` | ⬜ **0 字节占位** |
| `service/UploadExifTest.java` | ~~EXIF 剥离~~ | — | ⬜ **0 字节占位，已被 `controller/UploadApiTest` 取代，阶段六清理** |
| `service/AiDegradeTest.java` | ⭐ AI 不可用时降级不阻断发布 | `T-AI-004` | ⬜ **0 字节占位** |
| `task/DestroyIdempotentTest.java` | ⭐ TTL 销毁幂等（重复执行只销毁一次） | `T-TTL-004` | ⬜ **0 字节占位** |

---

## 十四、资源文件 `src/main/resources/`

| 文件 | 职责 | 关联文档 | 状态 |
|---|---|---|---|
| `mapper/PostMapper.xml` | ⚠️ **当前为空（仅 namespace 骨架）**：原计划的过滤链/搜索/计数回写 SQL 改用 `LambdaQueryWrapper` 实现；空文件会导致 MyBatis 启动失败，故保留骨架 | 项目结构文档 | ✅ 骨架（按设计保持为空） |
| `pinyin/pinyin.txt` | 汉字→拼音映射表 | 流程文档 5.3 | ⬜ |
| `sql/schema.sql` | **15 张表 DDL**（`CREATE TABLE IF NOT EXISTS` 幂等；第 14 张为阶段二新增的 `school`，第 15 张为阶段三新增的 `upload_record`） | 数据库设计 第二章 | ✅ |
| `sql/seed.sql` | 种子数据（管理员 / 敏感词库 / 危机资源，`INSERT IGNORE` 幂等） | 数据库设计 第六章 | ⬜ |

> **`schema.sql` 是最该优先完成的**：内容可从《数据库设计.md》第二章整段复制，改 `CREATE TABLE` 为 `CREATE TABLE IF NOT EXISTS` 即可。

### 14.1 ⚠️ 两个启动期的坑（已踩过，务必知道）

**坑 1：空的 Mapper XML 会导致启动失败**

```
Failed to parse mapping resource: 'target/classes/mapper/PostMapper.xml'
Caused by: SAXParseException: 文件提前结束
```

`application.yml` 配了 `mapper-locations: classpath*:mapper/**/*.xml`，MyBatis 会扫描该目录下**所有** xml 并解析。因此 `PostMapper.xml` 即便暂时没有 SQL，**也必须保留合法的 XML 骨架**（XML 声明 + DOCTYPE + `<mapper>` 根标签），不能是空文件。

**同理适用于所有 mapper xml** —— 以后新增 `CommentMapper.xml` 等文件时，先写骨架再填 SQL。

**坑 2：用 PowerShell 测接口看到中文乱码 —— 不是服务端问题**

```
{"redis":{"usage":"éæµè®¡æ° / ææè¯çæ¬å· ..."}}   ← 看起来像 bug，其实不是
```

**真相**：Spring Boot 3 的 JSON 响应头是 `Content-Type: application/json`，**不带 `charset=UTF-8`**（这是它的正常行为，RFC 8259 规定 JSON 默认 UTF-8）。而 **PowerShell 的 `Invoke-RestMethod` / `Invoke-WebRequest` 在没有 charset 时会按 Latin-1 解码**，于是中文变乱码。

**验证方法**：同一段字节按两种编码解码对比，UTF-8 正常就说明服务端没问题：

```powershell
$resp  = Invoke-WebRequest -Uri 'http://127.0.0.1:8080/api/v1/health' -UseBasicParsing
$bytes = $resp.RawContentStream.ToArray()
[System.Text.Encoding]::UTF8.GetString($bytes)                          # ✅ 中文正常
[System.Text.Encoding]::GetEncoding('ISO-8859-1').GetString($bytes)     # ❌ 乱码
```

**结论与建议**：
- **浏览器与 axios 默认按 UTF-8 处理 JSON，不受影响**，前端联调不会有这个问题。
- 用命令行测接口时，用上面显式 UTF-8 解码的写法，或者直接用 **Knife4j 页面**（`/doc.html`）测，不要被乱码误导去改服务端编码配置（`spring.mvc.charset.force` 对此**无效**，已试过）。

---

## 十五、建议的开工顺序

> 📖 **详细的逐阶段任务拆分（按文件、含每阶段验收标准与阶段内日程）见
> 《开发流程文档.md》第六章「开发阶段规划」** —— 本节的顺序表是简化版，
> 动手前先查那份，里面写明了每个阶段该产出哪些文件、验收标准是什么。

| 顺序 | 做什么 | 为什么 | 状态 |
|---|---|---|---|
| 1 | `sql/schema.sql` + `sql/seed.sql` | 后端一切的起点；**MySQL 服务需先启动**（需管理员权限） | ✅ schema.sql 与 seed.sql 均已完成（14 张表，重复执行幂等） |
| 2 | `common/result/*` + `common/exception/*` | 所有接口的返回格式基础 | ✅ 已完成 |
| 3 | 启动类 + `config/*`（Web/Redis/Knife4j） | 框架能力就位，能跑起来 | ✅ 已完成 |
| 4 | `entity/*` + `enums/*` + `mapper/*` | 数据层就位 | ✅ 已完成（14 entity / 13 enums / 14 mapper） |
| 5 | 按接口文档 3.1 → 3.2 → 3.3 → 3.12 顺序实现 | 先打通"注册登录 → 资料 → 上传 → 匿名身份 → 学校" | ✅ **阶段二已完成（16 个接口）** |
| 6 | `filter/*`（**最难点，放精力最充沛时做**） | 阶段四做 | ⬜ |
| 7 | `ai/*` + `task/*` | 阶段五做 | ⬜ |
| 8 | 阶段三：帖子 + 评论互动 + 信息流 | 核心业务闭环（3.4 / 3.5 共 11 个接口） | ⬜ 下一步 |

**当前已可运行**：

```bash
cd backend && mvn spring-boot:run
# 健康检查： http://localhost:8080/api/v1/health   （探活 MySQL 与 Redis）
# 接口文档： http://localhost:8080/api/v1/doc.html （Knife4j）
```

**当前测试状态**：`mvn test` → **45 个测试类 / 547 项全部通过**（阶段一 + 阶段二后端全部完成；阶段四任务 3 词库上下文已完成）。
另有 8 个 0 字节占位测试类（`AcAutomatonTest` / `TextNormalizerTest` / `WordFilterPerfTest` /
`NoIdentityLeakTest` / `LikeDedupTest` / `UploadExifTest` / `AiDegradeTest` / `DestroyIdempotentTest`），
它们**不含任何用例**，属阶段四～六待实现；`UploadExifTest` 的职责已由 `controller/UploadApiTest` 承担。

---

## 十六、四条跨模块硬约束（写代码前必读）

1. **敏感词检测**只调 `WordFilterService.check(text)`，不许手写关键词遍历。
2. **AI 调用**只调 `AiAuditService` / `AiReplyService`，不许在业务 Service 里直接写 HTTP。
3. **操作日志**只走 `@LogOperation` 注解 + AOP，不许手工 insert `operation_log`。
4. **匿名身份**只调 `AuthService.getOrCreateIdentity(postId, userId)`，不许自己随机昵称。
