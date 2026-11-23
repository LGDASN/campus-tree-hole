-- ============================================================================
--  迁移：新增话题表 + 预置 10 个话题（2026-11-23）
-- ----------------------------------------------------------------------------
--  背景：首页右栏「热门话题」改为**运营可控**（可增/删/改/隐藏），
--        因此话题从"由情绪标签现算"升级为实体表。
--
--  ⭐ 与帖子的关联方式：topic.emotion_tag 绑定一个情绪标签，
--     "话题下的帖子数" = 该标签的可见帖子数。不新增 post.topic_id，
--     因为帖子本来就有情绪标签，历史数据无需迁移。
--
--  ⚠️ 删除校验在后端做（有帖子的话题禁止删除，只能隐藏）；
--     本脚本只负责建表与初始 10 个话题（与 EmotionTag 枚举一一对应）。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `topic` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `code`        VARCHAR(32)  NOT NULL COMMENT '话题编码（唯一；小写字母/数字/下划线/连字符）',
  `name`        VARCHAR(32)  NOT NULL COMMENT '展示名（唯一）',
  `emotion_tag` VARCHAR(16)  DEFAULT NULL COMMENT '绑定的情绪标签；NULL=纯展示话题（无帖子，可删）',
  `sort_order`  INT          NOT NULL DEFAULT 0 COMMENT '排序权重：越大越靠前',
  `enabled`     TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否在用户端展示（0=隐藏，可随时恢复）',
  `created_at`  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at`  DATETIME(3)  DEFAULT NULL,
  `deleted_at`  DATETIME(3)  DEFAULT NULL COMMENT '软删（有帖子的话题禁止删除）',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`code`),
  UNIQUE KEY `uk_name` (`name`),
  KEY `idx_enabled_sort` (`enabled`, `sort_order` DESC, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='话题表（运营可控）';

-- 预置 10 个话题（与 EmotionTag 的 9 个具体情绪 + "未标注" 对齐；未标注默认隐藏）
INSERT INTO `topic` (`code`, `name`, `emotion_tag`, `sort_order`, `enabled`) VALUES
  ('happy',    '开心', 'happy',    90, 1),
  ('anxious',  '焦虑', 'anxious',  80, 1),
  ('sad',      '难过', 'sad',      70, 1),
  ('angry',    '愤怒', 'angry',    60, 1),
  ('help',     '求助', 'help',     50, 1),
  ('confess',  '表白', 'confess',  40, 1),
  ('complain', '吐槽', 'complain', 30, 1),
  ('thank',    '感恩', 'thank',    20, 1),
  ('slack',    '摸鱼', 'slack',    10, 1),
  ('untagged', '未标注', 'none',    0, 0)
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `emotion_tag` = VALUES(`emotion_tag`);
