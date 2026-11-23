-- ============================================================================
--  匿名校园树洞系统 —— 数据库建表脚本
-- ============================================================================
--  库名    : campus_tree_hole
--  引擎    : InnoDB
--  字符集  : utf8mb4 / utf8mb4_0900_ai_ci（必须 utf8mb4，否则存不下 emoji）
--  表数量  : 13 张
--
--  设计文档: 《数据库设计.md》第二章（本脚本与其一一对应）
--
--  【幂等性说明】
--  本脚本由 Spring Boot 启动时自动执行（application-dev.yml 的 spring.sql.init.mode=always），
--  因此全部使用 CREATE TABLE IF NOT EXISTS —— 重复启动不会报错、不会丢数据。
--
--  【编码坑提醒】
--  若手工用 mysql 命令行执行本文件，必须加 --default-character-set=utf8mb4，
--  否则中文会按 GBK 解码写库，出现"分类名乱码"（上一个项目踩过此坑）：
--      mysql --default-character-set=utf8mb4 -uroot -p campus_tree_hole < schema.sql
--  Spring Boot 自动执行时按 UTF-8 读文件，不受影响。
--
--  【全文索引说明】
--  post.content 使用 ngram 分词器（中文必需，默认分词器对中文无效）。
--  已验证本机 MySQL 环境：ngram FTPARSER 为 ACTIVE，ngram_token_size = 2。
--  若换到未启用 ngram 的环境，本脚本会在该行报错，届时可删掉该 FULLTEXT 行，
--  搜索降级为 content LIKE '%关键词%'（本项目数据量下完全可用）。
-- ============================================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ============================================================================
-- 1. user —— 用户账号表
-- ============================================================================
-- 管理员判定：role 字段区分（user / auditor / admin）。注册一律默认 user，
-- 管理端账号不开放注册入口，由 seed.sql 插入。
-- 隐私约束：phone 是敏感字段，任何用户端接口都不得返回；管理端返回脱敏值。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `user` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone`         VARCHAR(20)  NOT NULL COMMENT '手机号（唯一，登录账号；接口返回时脱敏）',
  `password_hash` VARCHAR(100) NOT NULL COMMENT '密码哈希（BCrypt）',
  `school`        VARCHAR(128) NOT NULL COMMENT '所属学校（内容围墙依据，注册时选择）',
  `role`          VARCHAR(16)  NOT NULL DEFAULT 'user' COMMENT '角色: user普通用户/auditor审核员/admin管理员',
  `status`        VARCHAR(16)  NOT NULL DEFAULT 'normal' COMMENT '账号状态: normal正常/muted禁言/limited限流/banned封禁',
  `ban_until`     DATETIME(3)  DEFAULT NULL COMMENT '禁言或封禁到期时间（NULL=未禁；到期由定时任务解除）',
  `ban_reason`    VARCHAR(255) DEFAULT NULL COMMENT '禁言/封禁原因（告知用户）',
  `last_login_at` DATETIME(3)  DEFAULT NULL COMMENT '最后登录时间',
  -- ---- 通知偏好（FR-NOTI-005，接口 3.1.9）----
  -- ⚠️ 这里刻意只有 3 列：审核类通知（audit_notify）**不落库**，因为它恒为 true
  --    （审核结果是必要告知，不是营销信息，不允许关闭）。
  --    给一个"永远只能是 1"的列建字段，只会让后来者误以为它可以被改成 0。
  `like_notify`     TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否接收点赞通知（0否/1是）',
  `favorite_notify` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否接收收藏通知（0否/1是）',
  `comment_notify`  TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否接收评论通知（0否/1是）',
  `created_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_phone` (`phone`),
  KEY `idx_school_status` (`school`, `status`),
  KEY `idx_role` (`role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户账号表';

-- ============================================================================
-- 2. anonymous_identity —— 匿名身份表（★ 核心隔离表）
-- ============================================================================
-- ⭐ 本设计最关键的一张表。post/comment 表不存 user_id，只存本表的 id，
--    使"拖走帖子表"拿不到发帖人，必须先攻破本表（纵深防御）。
--
-- 三条硬规则（改本表前必读）：
--   ① 贴内稳定   —— 同一 post_id 下同一 user_id 恒返回同一 display_name（靠 uk_post_user）
--   ② 跨贴重随机 —— 不同 post_id 之间必须重新随机（否则搜索昵称即可聚合一个人全部发言）
--   ③ 贴内不撞名 —— 同一帖子内不同用户昵称互不相同（靠 uk_post_name，冲突则重试）
--
-- 唯一索引与 NULL 的关系：post_id 允许 NULL（日抛身份尚未绑帖），
-- 而 MySQL 唯一索引不约束 NULL —— 这是刻意的，日抛身份由 expire_at + 应用层控制。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `anonymous_identity` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '匿名身份ID（对外唯一可见的标识）',
  `user_id`      BIGINT UNSIGNED NOT NULL COMMENT '⭐真实用户ID(逻辑外键->user.id)。接口层绝不暴露，仅服务端内部方法可读',
  `post_id`      BIGINT UNSIGNED DEFAULT NULL COMMENT '该身份绑定的帖子ID（楼主身份；NULL=尚未绑定，用于日抛身份）',
  `display_name` VARCHAR(32)  NOT NULL COMMENT '展示用随机昵称，如"今晚的橘猫"',
  `avatar_seed`  VARCHAR(64)  NOT NULL DEFAULT '' COMMENT '匿名头像生成种子（前端据此本地生成几何图形，不使用用户上传图）',
  `scope`        VARCHAR(16)  NOT NULL DEFAULT 'post' COMMENT '身份作用域: post贴抛(随帖子)/daily日抛(当日有效)',
  `expire_at`    DATETIME(3)  DEFAULT NULL COMMENT '日抛身份失效时间（当日 23:59:59；贴抛为 NULL）',
  `created_at`   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_post_user` (`post_id`, `user_id`) COMMENT '⭐同贴内同一用户身份稳定（贴抛身份的核心约束）',
  UNIQUE KEY `uk_post_name` (`post_id`, `display_name`) COMMENT '⭐同贴内昵称不撞车',
  KEY `idx_user_scope` (`user_id`, `scope`),
  KEY `idx_expire` (`expire_at`) COMMENT '日抛身份过期清理'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='匿名身份表(核心隔离表)';

-- ============================================================================
-- 3. post —— 帖子表（含 TTL 销毁）
-- ============================================================================
-- ⭐ 注意：本表不存 user_id，只存 anonymous_identity_id（见上表说明）
--
-- TTL 销毁的幂等性靠 destroyed_at 做乐观锁（《开发流程文档.md》5.2①）：
--   UPDATE post SET status='destroyed', destroyed_at=NOW(3)
--    WHERE id=? AND destroyed_at IS NULL;
--   受影响行数=1 才表示"抢到销毁权"，据此决定是否继续删图片/隐藏评论。
--   禁止写成"先 SELECT 查状态再判断" —— 那是并发下必然重复执行的写法。
--
-- IP 归属地只到省级，绝不落完整 IP（E-02 隐私工程要求）。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `post` (
  `id`                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '帖子ID',
  `school`                VARCHAR(128) NOT NULL COMMENT '归属学校（内容围墙依据，来自发帖人 user.school）',
  `anonymous_identity_id` BIGINT UNSIGNED NOT NULL COMMENT '⭐匿名身份ID(逻辑外键->anonymous_identity.id)。注意：本表不存 user_id',
  `title`                 VARCHAR(60) NOT NULL DEFAULT '' COMMENT '⭐标题（列表/热门区/详情展示；未传时由正文前 24 字生成）',
  `content`               TEXT NOT NULL COMMENT '正文（1-2000字）',
  `emotion_tag`           VARCHAR(16) NOT NULL DEFAULT 'none' COMMENT '情绪标签: none/happy/anxious/sad/angry/help/confess/complain/thank/slack',
  `status`                VARCHAR(16) NOT NULL DEFAULT 'published' COMMENT '帖子状态: draft/pending/published/self_only/blocked/destroyed/deleted',
  `ttl_seconds`           INT UNSIGNED DEFAULT NULL COMMENT '定时销毁时长(秒)；NULL=永久不销毁',
  `destroy_at`            DATETIME(3) DEFAULT NULL COMMENT '到期销毁时间 = created_at + ttl_seconds（定时任务扫描依据）',
  `destroyed_at`          DATETIME(3) DEFAULT NULL COMMENT '实际销毁时间（NULL=未销毁；⭐幂等判据）',
  `like_count`            INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '点赞数（冗余计数）',
  `comment_count`         INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '评论数（冗余计数）',
  `favorite_count`        INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '收藏数（冗余计数）',
  `report_count`          INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '举报数（冗余计数，达阈值自动升级审核优先级）',
  `ip_region`             VARCHAR(32) DEFAULT NULL COMMENT 'IP归属地（⭐仅省级或"校内/校外"，绝不落完整IP）',
  `created_at`            DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`            DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  `deleted_at`            DATETIME(3) DEFAULT NULL COMMENT '软删除时间（作者删除；NULL=未删除）',
  PRIMARY KEY (`id`),
  KEY `idx_school_status_created` (`school`, `status`, `created_at`) COMMENT '首页列表：围墙+状态+时间倒序（字段顺序不可换）',
  KEY `idx_destroy` (`destroy_at`) COMMENT '⭐TTL 销毁扫描（只扫 destroy_at 非空的）',
  KEY `idx_identity` (`anonymous_identity_id`) COMMENT '按匿名身份反查（个人中心"我的树洞"）',
  KEY `idx_emotion` (`school`, `emotion_tag`, `status`) COMMENT '情绪标签筛选',
  FULLTEXT KEY `ft_content` (`content`) WITH PARSER ngram COMMENT '关键词搜索（ngram 中文分词必需；不可用时降级 LIKE）'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='帖子表(含TTL销毁)';

-- ============================================================================
-- 4. post_image —— 帖子图片表
-- ============================================================================
-- ⭐ exif_stripped 是本项目最容易忽略但后果最严重的字段。
--    手机拍的照片默认带 GPS 坐标，不剥离则用户匿名发的每张图都能被定位。
--    上传流程必须校验此字段为 1，剥离失败则剔除该图并告警
--    （宁可用不了图，也不能让带 GPS 的图流出）。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `post_image` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `post_id`       BIGINT UNSIGNED NOT NULL COMMENT '帖子ID(逻辑外键->post.id)',
  `url`           VARCHAR(255) NOT NULL COMMENT '图片相对路径，如 /uploads/2026/11/xxx.jpg',
  `thumb_url`     VARCHAR(255) DEFAULT NULL COMMENT '缩略图路径（列表页用，避免加载原图）',
  `size_bytes`    INT UNSIGNED NOT NULL COMMENT '文件大小(字节)',
  `mime_type`     VARCHAR(64)  NOT NULL COMMENT '真实MIME类型: image/jpeg,image/png,image/webp,image/gif（服务端探测，不信任扩展名）',
  `exif_stripped` TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '⭐EXIF是否已剥离(1=已剥离)。0表示剥离失败，须告警且该图不得进入发布流程',
  `sort_order`    SMALLINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '展示顺序',
  `created_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_post` (`post_id`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='帖子图片表(含EXIF剥离标记)';

-- ============================================================================
-- 5. comment —— 评论表
-- ============================================================================
-- 层级约束：最多二级。parent_id 只允许指向一级评论，禁止指向二级评论
--          （服务层校验，否则会退化成无限嵌套）。
-- 评论者使用与楼主不同的匿名身份，但在同一帖子内身份稳定。
-- 回复某人时 @ 的是匿名昵称，绝不是真实姓名（BR-071 点名挂人约束）。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `comment` (
  `id`                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `post_id`               BIGINT UNSIGNED NOT NULL COMMENT '帖子ID(逻辑外键->post.id)',
  `parent_id`             BIGINT UNSIGNED DEFAULT NULL COMMENT '父评论ID(NULL=一级评论；二级评论指向一级评论ID)',
  `anonymous_identity_id` BIGINT UNSIGNED NOT NULL COMMENT '⭐评论者匿名身份ID（复用该贴的匿名身份，与楼主身份互不相同）',
  `content`               VARCHAR(1000) NOT NULL COMMENT '评论内容',
  `status`                VARCHAR(16) NOT NULL DEFAULT 'published' COMMENT '状态: 同 post.status',
  `created_at`            DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `deleted_at`            DATETIME(3) DEFAULT NULL COMMENT '软删除时间',
  PRIMARY KEY (`id`),
  KEY `idx_post_created` (`post_id`, `created_at`) COMMENT '详情页评论列表',
  KEY `idx_parent` (`parent_id`) COMMENT '二级回复聚合',
  KEY `idx_identity` (`anonymous_identity_id`) COMMENT '个人中心"我的评论"'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='评论表';

-- ============================================================================
-- 6. like_record —— 点赞与收藏表
-- ============================================================================
-- ⭐ uk_user_target_type 是本项目最容易写错的一个索引。
--
-- 去重键必须是 user_id（真实用户），绝不能是 anonymous_identity_id。
-- 原因：若按匿名身份去重，用户只要重新发一个帖子拿到新的匿名身份，
--      就能对同一条内容重复点赞 —— 热度排序立刻失真，且这是刷赞最省力的路径。
--
-- 用 user_id 去重顺带证明了"匿名不等于无追踪"：前台看不到谁点的赞，
-- 但系统知道，且能防刷。（答辩可讲的细节）
-- ============================================================================
CREATE TABLE IF NOT EXISTS `like_record` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '⭐真实用户ID（去重键必须是 user_id，见文件头说明）',
  `target_type` VARCHAR(16) NOT NULL COMMENT '目标类型: post帖子/comment评论',
  `target_id`   BIGINT UNSIGNED NOT NULL COMMENT '目标ID',
  `type`        VARCHAR(16) NOT NULL COMMENT '类型: like点赞/favorite收藏',
  `created_at`  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_target_type` (`user_id`, `target_type`, `target_id`, `type`) COMMENT '⭐防重复点赞/收藏',
  KEY `idx_target` (`target_type`, `target_id`, `type`) COMMENT '查询某内容的点赞数/点赞列表'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='点赞与收藏表';

-- ============================================================================
-- 7. report —— 举报表
-- ============================================================================
-- uk_reporter_target：同一人对同一目标只能举报一次。若不加此约束，
--   一个用户狂点举报就能把任意内容顶上 urgent 优先级 —— 这是最容易被滥用的机制。
--
-- reporter_id 是敏感字段：绝不在任何接口返回给被举报方。
--   举报人一旦可能被识别，就没人敢举报了。
--
-- 举报理由 → 默认优先级映射（在 Service 层实现，决定 audit_task.priority）：
--   urgent 紧急: bullying / politics / privacy / self_harm
--   high   高  : abuse / porn / rumor
--   medium 中  : ad / other
-- ============================================================================
CREATE TABLE IF NOT EXISTS `report` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `reporter_id`   BIGINT UNSIGNED NOT NULL COMMENT '⭐举报人ID(敏感字段，接口绝不返回给被举报方)',
  `target_type`   VARCHAR(16) NOT NULL COMMENT '目标类型: post帖子/comment评论',
  `target_id`     BIGINT UNSIGNED NOT NULL COMMENT '目标ID',
  `reason_code`   VARCHAR(16) NOT NULL COMMENT '举报理由: abuse辱骂/bullying霸凌/porn色情/ad广告/rumor谣言/politics涉政/privacy隐私/self_harm自伤/other其他',
  `reason_detail` VARCHAR(500) DEFAULT NULL COMMENT '补充说明',
  `evidence_urls` JSON DEFAULT NULL COMMENT '证据截图URL列表',
  `status`        VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT '状态: pending待处理/processing处理中/valid成立/invalid不成立/duplicate重复',
  `handler_id`    BIGINT UNSIGNED DEFAULT NULL COMMENT '处理人ID(管理员)',
  `handle_result` VARCHAR(500) DEFAULT NULL COMMENT '处理结论（同步告知举报人，但不含被举报方隐私细节）',
  `handled_at`    DATETIME(3) DEFAULT NULL COMMENT '处理时间',
  `created_at`    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_reporter_target` (`reporter_id`, `target_type`, `target_id`) COMMENT '⭐防重复举报（同一人对同一目标只能举报一次）',
  KEY `idx_target_status` (`target_type`, `target_id`, `status`) COMMENT '查某内容的所有举报',
  KEY `idx_status_created` (`status`, `created_at`) COMMENT '管理端举报列表'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='举报表';

-- ============================================================================
-- 8. audit_task —— 审核任务表
-- ============================================================================
-- 汇总三个来源的待审内容：敏感词拦截(word) / 用户举报(report) / AI 识别(ai)。
--
-- ⭐ 举报合并靠 uk_target_source，不靠"先查后插"：
--   新举报进来时插入冲突 → 捕获异常 → 只把 post.report_count + 1，不新建任务。
--   若写成"先 SELECT 有没有待处理任务，没有就 INSERT"，
--   两个用户同时举报会产生两个任务 —— 这是并发下必然出现的重复。
--
-- ⭐ 队列排序必须用 FIELD() 显式指定优先级顺序：
--   ORDER BY FIELD(priority,'urgent','high','medium','low'), created_at ASC
--   priority 是 VARCHAR，直接 ORDER BY 会得到字典序
--   （high < low < medium < urgent）—— 完全错误的顺序，且不报错，非常隐蔽。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `audit_task` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `target_type`   VARCHAR(16) NOT NULL COMMENT '目标类型: post帖子/comment评论',
  `target_id`     BIGINT UNSIGNED NOT NULL COMMENT '目标ID',
  `source`        VARCHAR(16) NOT NULL COMMENT '来源: word敏感词命中/report用户举报/ai AI识别',
  `priority`      VARCHAR(16) NOT NULL DEFAULT 'medium' COMMENT '优先级: low/medium/high/urgent',
  `machine_score` DECIMAL(5,4) DEFAULT NULL COMMENT 'AI风险分0-1（source=ai时有值）',
  `status`        VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT '状态: pending待领取/processing处理中/done已完成',
  `assignee_id`   BIGINT UNSIGNED DEFAULT NULL COMMENT '处理人ID',
  `deadline_at`   DATETIME(3) DEFAULT NULL COMMENT '超时时间点（urgent=创建后15分钟，超时提醒）',
  `result`        VARCHAR(16) DEFAULT NULL COMMENT '处置结果: pass通过/limit限流/block屏蔽/ban封号',
  `reason`        VARCHAR(500) DEFAULT NULL COMMENT '处置理由（必填，同步告知作者）',
  `created_at`    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`    DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_target_source` (`target_type`, `target_id`, `source`) COMMENT '同一内容同一来源只建一个任务（⭐举报合并的依据）',
  KEY `idx_status_priority_created` (`status`, `priority`, `created_at`) COMMENT '⭐审核队列排序：待处理 + 优先级 + 时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='审核任务表(机审+举报汇总队列)';

-- ============================================================================
-- 9. sensitive_word —— 敏感词库表
-- ============================================================================
-- 热更新机制（FR-WORD-003）：词库全量加载到内存构建 AC 自动机，
--   版本号 = SELECT MAX(updated_at), COUNT(*) WHERE enabled=1，
--   定时任务每 60 秒比对，变化则重建自动机并原子替换 → 增删改词条不需重启服务。
--
-- action 四档语义（与《需求规约书.md》一致）：
--   log       —— 无影响，正常发布，仅记日志
--   replace   —— 命中部分替换为 *，正常发布
--   intercept —— 提示"内容正在审核"，状态置 pending，进审核队列
--   reject    —— 直接拒绝提交，提示修改（不建任务，仅记 category 用于统计）
--
-- ⚠️ 真实的涉政敏感词不入仓库！seed.sql 只放演示用弱违规词。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `sensitive_word` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `word`       VARCHAR(128) NOT NULL COMMENT '词条内容（match_type=regex 时存正则表达式）',
  `match_type` VARCHAR(16) NOT NULL DEFAULT 'contains' COMMENT '匹配方式: exact精确/contains包含/regex正则',
  `category`   VARCHAR(16) NOT NULL COMMENT '分类: politics涉政/porn色情/abuse辱骂/ad广告/privacy隐私/self_harm自伤/other其他',
  `action`     VARCHAR(16) NOT NULL COMMENT '命中动作: log仅记录/replace替换为*/intercept拦截待审/reject直接拒绝',
  `enabled`    TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
  `hit_count`  BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计命中次数（词库优化依据）',
  `remark`     VARCHAR(255) DEFAULT NULL COMMENT '备注（为什么加这个词）',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_word_category` (`word`, `category`) COMMENT '同一分类下词条不重复',
  KEY `idx_enabled_category` (`enabled`, `category`) COMMENT '构建自动机时按启用状态全量加载'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='敏感词库表';

-- ============================================================================
-- 10. ai_label —— AI 内容识别结果表
-- ============================================================================
-- emotion_source 必须区分"用户手选"与"AI 推断"，
--   否则无法回答"这个情绪标签是用户自己选的还是机器猜的"——关系到统计可信度。
-- provider 记录服务商与版本，用于回溯"某次误判是不是换了模型之后出现的"
--   （没有版本记录的 AI 效果对比是没法做的）。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `ai_label` (
  `id`                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `target_type`       VARCHAR(16) NOT NULL COMMENT '目标类型: post帖子/comment评论',
  `target_id`         BIGINT UNSIGNED NOT NULL COMMENT '目标ID',
  `provider`          VARCHAR(64) NOT NULL DEFAULT '' COMMENT '服务商标识与版本，如 aliyun-green/1.0',
  `risk_score`        DECIMAL(5,4) NOT NULL DEFAULT 0.0000 COMMENT '综合风险分0-1（≥阈值转人工）',
  `labels`            JSON DEFAULT NULL COMMENT '命中标签明细，如 [{"label":"abuse","score":0.93}]',
  `emotion_guess`     VARCHAR(16) DEFAULT NULL COMMENT 'AI推断的情绪标签（与用户手选区分）',
  `emotion_source`    VARCHAR(16) NOT NULL DEFAULT 'user' COMMENT '情绪标签来源: user用户手选/ai AI推断',
  `is_false_positive` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '管理端标记的误判（用于后续优化）',
  `created_at`        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_target` (`target_type`, `target_id`) COMMENT '一条内容只保留一条最新识别结果（重复识别则覆盖）',
  KEY `idx_score` (`risk_score`) COMMENT '按风险分筛查'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI内容识别结果表';

-- ============================================================================
-- 11. ai_reply —— AI 暖心回复表（★ 含强制标识字段）
-- ============================================================================
-- ⭐ 为什么把"AI 标识"做成数据库字段而不是前端写死文案？
--   因为它是法定义务（《互联网信息服务深度合成管理规定》第17条、
--   《人工智能生成合成内容标识办法》第4条），要求"在生成内容的合理位置显著标识"。
--   做成字段有三层好处：
--     ① 接口必须返回 —— 前端拿不到就无法渲染，倒逼标识不被漏掉
--     ② 不可篡改   —— is_ai_generated 默认值 1 且服务层禁止修改
--     ③ 可审计     —— 数据库里能直接查出"哪些内容标了 AI"
--   答辩回答点："我们把合规要求落到了数据模型里，而不是靠前端记得写一行提示。"
--
-- uk_post：同一帖子最多 1 条 AI 回复（防刷屏，BR-054）。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `ai_reply` (
  `id`                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `post_id`            BIGINT UNSIGNED NOT NULL COMMENT '帖子ID(逻辑外键->post.id)',
  `content`            VARCHAR(1000) NOT NULL COMMENT 'AI生成的回复内容',
  `provider`           VARCHAR(64) NOT NULL DEFAULT '' COMMENT '服务商标识与版本',
  `is_ai_generated`    TINYINT(1) NOT NULL DEFAULT 1 COMMENT '⭐恒为1：标识本内容由AI生成。禁止改写为0（法定义务）',
  `ai_disclosure_text` VARCHAR(128) NOT NULL DEFAULT '本回复由 AI 生成' COMMENT '⭐展示用标识文案，不可为空。任何渲染此内容的接口必须返回',
  `review_status`      VARCHAR(16) NOT NULL DEFAULT 'pending' COMMENT '审核状态: pending待审/passed通过/rejected拒绝（AI回复本身也须过审）',
  `user_feedback`      VARCHAR(16) DEFAULT NULL COMMENT '用户反馈: helpful有帮助/useless无帮助',
  `created_at`         DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_post` (`post_id`) COMMENT '⭐同一帖子最多1条AI回复（防刷屏，BR-054）',
  KEY `idx_review_status` (`review_status`) COMMENT '管理端抽查未过审的AI回复'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI暖心回复表(含强制标识字段)';

-- ============================================================================
-- 12. notification —— 站内通知表
-- ============================================================================
-- 两条隐私约束（写代码时注意）：
--   ① 通知内容不得暴露对方身份 —— 写"有人回复了你的树洞"，
--      而不是"今晚的橘猫回复了你"（连昵称都不给最稳，避免时间序列关联）
--   ② 点赞通知必须聚合 —— 5 人点赞同一条帖子只发 1 条"5 人赞了你的树洞"，
--      否则用户能通过通知的时间与数量推断活跃用户的在线规律
-- ============================================================================
CREATE TABLE IF NOT EXISTS `notification` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT UNSIGNED NOT NULL COMMENT '接收人ID',
  `type`        VARCHAR(16) NOT NULL COMMENT '类型: comment评论/reply回复/like点赞/favorite收藏/audit审核结果/report举报处理/system系统',
  `title`       VARCHAR(128) NOT NULL COMMENT '标题',
  `content`     VARCHAR(500) NOT NULL DEFAULT '' COMMENT '内容（不含任何他人身份信息）',
  `target_type` VARCHAR(16) DEFAULT NULL COMMENT '跳转目标类型: post/comment',
  `target_id`   BIGINT UNSIGNED DEFAULT NULL COMMENT '跳转目标ID',
  `is_read`     TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已读',
  `read_at`     DATETIME(3) DEFAULT NULL COMMENT '已读时间',
  `created_at`  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_user_read_created` (`user_id`, `is_read`, `created_at`) COMMENT '未读数统计 + 通知列表分页'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内通知表';

-- ============================================================================
-- 13. operation_log —— 操作审计日志表
-- ============================================================================
-- ⭐ 本表只增不改不删 —— 管理端不提供任何删除入口（NFR-S-010）。
--   审计日志的价值就在不可篡改：如果管理端能删日志，日志就失去全部意义，
--   因为滥用者第一步就是删掉自己的记录。
--
-- 写入统一走 @OperationLog 注解 + AOP 切面，不允许手工 insert。
--
-- before/after_snapshot 只记录变更的字段（如 {"status":"blocked"}），
--   刻意不把整篇内容抄进日志 —— 日志长期保留，若抄了内容全文，
--   等于内容"删了还在"，与 TTL 销毁机制直接冲突。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `operation_log` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `operator_id`     BIGINT UNSIGNED NOT NULL COMMENT '操作人ID',
  `operator_role`   VARCHAR(16) NOT NULL COMMENT '操作人角色（留痕当时的角色，角色变更后历史记录不改）',
  `action`          VARCHAR(64) NOT NULL COMMENT '操作类型: BAN_USER/MUTE_USER/BLOCK_POST/LIMIT_POST/DELETE_COMMENT/EDIT_WORD/EDIT_AI_CONFIG/EDIT_PARAM/EDIT_SCHOOL',
  `target_type`     VARCHAR(16) DEFAULT NULL COMMENT '目标类型: user/post/comment/word/config/school',
  `target_id`       BIGINT UNSIGNED DEFAULT NULL COMMENT '目标ID（config 类操作可为空）',
  `reason`          VARCHAR(500) NOT NULL COMMENT '⭐操作理由（强制填写，不可为空）',
  `before_snapshot` JSON DEFAULT NULL COMMENT '变更前快照',
  `after_snapshot`  JSON DEFAULT NULL COMMENT '变更后快照',
  `created_at`      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  KEY `idx_operator_created` (`operator_id`, `created_at`) COMMENT '按操作人查',
  KEY `idx_target` (`target_type`, `target_id`) COMMENT '按目标对象查"这条内容被谁动过"',
  KEY `idx_action_created` (`action`, `created_at`) COMMENT '按操作类型统计'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='操作审计日志表';

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
-- 14. school —— 学校白名单表（内容围墙的配置源）
-- ============================================================================
-- ⭐ 为什么这张表要单独存在，而不是放在"系统参数配置"里：
--    学校不是标量参数，而是**实体** —— 有名称、启用状态，将来还会有 ID 关联。
--    塞进键值对参数表会导致：① 无法单独停用某校而不动其他配置；
--    ② 前后端都把学校当"字符串数组"处理，越往后越难改成实体表。
--
-- ⚠️ 关于 user.school / post.school 仍存"名称字符串"而非外键：
--    历史数据以名称为准（改名会断裂，这是已知取舍）。本表是**白名单与启用状态的来源**，
--    不替代 user.school 的存储。isAllowed() 用名称比对，因此本表的 name 必须与
--    user.school 里的值逐字一致。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `school` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键（对外即接口返回的 id）',
  `name`       VARCHAR(128) NOT NULL COMMENT '学校名称（⭐ 与 user.school 逐字一致；全局唯一）',
  `enabled`    TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用（0 停用/1 启用；停用后不再出现在注册选项中）',
  `created_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_school_name` (`name`) COMMENT '⭐ 学校名唯一（并发新增时兜底，与 uk_phone 同一套思路）',
  KEY `idx_enabled` (`enabled`) COMMENT '公开列表按启用状态过滤'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学校白名单表';

-- ============================================================================
-- 15. upload_record —— 图片上传记录表
-- ============================================================================
-- ⭐ 为什么需要这张表（本项目实现发帖时发现的真实缺口）：
--    接口 3.2.1 只落磁盘并返回相对路径，**不写任何业务表**（设计如此，避免孤儿记录）。
--    但发帖（3.4.1）的 `images` 字段是**字符串数组**（只有 url），
--    而 post_image 表需要 thumb_url / size_bytes / mime_type / exif_stripped ——
--    这些信息在请求里根本传不过来。
--    同时 3.2.1 承诺"引用了未上传成功或不属于本人会话的图片路径 → 20005"，
--    而没有这张表就**无法判断归属**。
--
--    本表把"上传"这件事本身留痕：谁传的、传的什么、有没有被帖子引用。
--    它带来三个能力：
--      ① 归属校验：发帖时校验 url 属于当前用户（否则可盗用他人的图）
--      ② 元数据补全：thumb_url / size / mime 从本表取，不必改接口契约
--      ③ 孤儿回收：referenced=0 且超过 24 小时的文件可安全清理
--
-- ⚠️ 与 post_image 的分工：本表记"上传过什么"，post_image 记"帖子用了哪几张"。
--    一张图可能上传后从未使用（用户传了又删），那时只有本表有记录。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `upload_record` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`       BIGINT UNSIGNED NOT NULL COMMENT '上传者ID（归属校验依据）',
  `url`           VARCHAR(255) NOT NULL COMMENT '主图相对路径（发帖时回传的就是它）',
  `thumb_url`     VARCHAR(255) DEFAULT NULL COMMENT '缩略图相对路径',
  `size_bytes`    BIGINT UNSIGNED DEFAULT NULL COMMENT '处理后的文件大小',
  `mime_type`     VARCHAR(64)  DEFAULT NULL COMMENT '服务端探测的真实 MIME',
  `exif_stripped` TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否已剥离 EXIF（本项目恒为 1，留痕便于审计）',
  `referenced`    TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否已被某个帖子引用（孤儿清理依据）',
  `created_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_url` (`url`) COMMENT '同一路径只应有一条上传记录',
  KEY `idx_user_created` (`user_id`, `created_at`) COMMENT '按上传者查（归属校验走这里）',
  KEY `idx_orphan` (`referenced`, `created_at`) COMMENT '孤儿清理扫描'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='图片上传记录表';

-- ============================================================================
-- 16. post_view —— 浏览记录表（"常逛的帖子"数据源，3.1.10）
-- ============================================================================
-- ⭐ 为什么单独建表而不是给 post 加 view_count：
--    ① 需求是"**我**常逛哪些帖子"，是**人 × 帖**的二元关系，不是帖子自身属性；
--       给 post 加一列只能记"总浏览量"，做不出个人榜单。
--    ② 用 (user_id, post_id) 唯一索引 + 原子自增，天然幂等：同一条刷新 10 次也只是一行、计数 +10，
--       不会产生 10 行垃圾。
--    ③ 记录里**只有 user_id 与 post_id**，不含任何身份信息 —— 它本身就是"谁看过什么"，
--       所以接口只对本人在登录态下开放，绝不出现在任何公开响应里。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `post_view` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`        BIGINT UNSIGNED NOT NULL COMMENT '浏览者（真实用户，仅本人可查）',
  `post_id`        BIGINT UNSIGNED NOT NULL COMMENT '被浏览的帖子',
  `view_count`     INT UNSIGNED    NOT NULL DEFAULT 1 COMMENT '累计浏览次数（常逛排序依据）',
  `last_viewed_at` DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '最近一次浏览时间（次级排序）',
  `created_at`     DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '首次浏览时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_post` (`user_id`, `post_id`) COMMENT '同一人同一帖只保留一行（ON DUPLICATE KEY 自增）',
  KEY `idx_user_freq` (`user_id`, `view_count` DESC, `last_viewed_at` DESC) COMMENT '常逛列表：按次数倒序，同次数按最近时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='浏览记录表（常逛的帖子）';

-- ============================================================================
--  建表完成（16 张）
-- ============================================================================
--  1. user                用户账号
--  2. anonymous_identity  ⭐ 匿名身份（核心隔离表）
--  3. post                帖子（含 TTL 销毁）
--  4. post_image          帖子图片（含 EXIF 剥离标记）
--  5. comment             评论
--  6. like_record         点赞与收藏
--  7. report              举报
--  8. audit_task          审核任务
--  9. sensitive_word      敏感词库
-- 10. ai_label            AI 识别结果
-- 11. ai_reply            ⭐ AI 暖心回复（含强制标识字段）
-- 12. notification        站内通知
-- 13. operation_log       操作审计日志
-- 14. school              ⭐ 学校白名单（内容围墙配置源）
-- 15. upload_record       ⭐ 图片上传记录（归属校验 + 元数据补全 + 孤儿回收）
-- 16. post_view           ⭐ 浏览记录（"常逛的帖子"；人×帖 唯一，原子自增）
--
-- 下一步：执行 seed.sql 插入种子数据（管理员账号 / 敏感词库 / 演示帖子 / 演示学校）
-- ============================================================================
