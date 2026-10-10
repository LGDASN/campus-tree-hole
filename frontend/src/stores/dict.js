// 静态字典：码值字符串与《接口文档.md》1.4、《数据库设计.md》第三节逐字一致。
// 改枚举三处一起改（数据库文档 → 后端 enums → 本文件），先改文档再改代码。

// 情绪标签（10 类，需求规约书 6.2.14）
export const emotionTags = [
  { value: 'none', label: '未标注' },
  { value: 'happy', label: '开心' },
  { value: 'anxious', label: '焦虑' },
  { value: 'sad', label: '难过' },
  { value: 'angry', label: '愤怒' },
  { value: 'help', label: '求助' },
  { value: 'confess', label: '表白' },
  { value: 'complain', label: '吐槽' },
  { value: 'thank', label: '感恩' },
  { value: 'slack', label: '摸鱼' },
]

// 举报理由（9 类 + 优先级，接口文档 3.6.1；正式数据由 GET /reports/reasons 返回，此为本阶段静态默认值）
export const reportReasons = [
  { value: 'bullying', label: '网络霸凌/骚扰', priority: 'urgent' },
  { value: 'abuse', label: '人身攻击/辱骂', priority: 'high' },
  { value: 'porn', label: '色情低俗', priority: 'high' },
  { value: 'rumor', label: '虚假信息/谣言', priority: 'high' },
  { value: 'politics', label: '涉政违法', priority: 'urgent' },
  { value: 'privacy', label: '泄露他人隐私', priority: 'urgent' },
  { value: 'self_harm', label: '自伤/自杀倾向', priority: 'urgent' },
  { value: 'ad', label: '广告营销', priority: 'medium' },
  { value: 'other', label: '其他', priority: 'medium' },
]

// 敏感词分类（7 类，数据库设计 §9）
export const wordCategories = [
  { value: 'politics', label: '涉政' },
  { value: 'porn', label: '色情' },
  { value: 'abuse', label: '辱骂' },
  { value: 'ad', label: '广告' },
  { value: 'privacy', label: '隐私' },
  { value: 'self_harm', label: '自伤' },
  { value: 'other', label: '其他' },
]

// 敏感词命中动作（4 档，数据库设计 §9）
export const wordActions = [
  { value: 'log', label: '仅记录' },
  { value: 'replace', label: '替换为*' },
  { value: 'intercept', label: '拦截待审' },
  { value: 'reject', label: '直接拒绝' },
]

// 处置理由模板（9 条，接口文档 3.8.4；正式数据由 GET /audit/reasons 返回，此为本阶段静态默认值）
export const auditReasons = [
  { value: 'abuse', label: '包含人身攻击/辱骂内容' },
  { value: 'bullying', label: '包含网络霸凌/骚扰内容' },
  { value: 'porn', label: '包含色情低俗内容' },
  { value: 'ad', label: '包含广告营销内容' },
  { value: 'rumor', label: '包含虚假信息/谣言' },
  { value: 'privacy', label: '泄露他人隐私信息' },
  { value: 'politics', label: '包含违法违规内容' },
  { value: 'pointing', label: '包含指向特定个人的点名/挂人信息' },
  { value: 'other', label: '其他（请补充说明）' },
]

// 帖子状态机（7 态，接口文档 1.4）
export const postStatus = [
  { value: 'draft', label: '草稿' },
  { value: 'pending', label: '审核中' },
  { value: 'published', label: '已发布' },
  { value: 'self_only', label: '仅自己可见' },
  { value: 'blocked', label: '已屏蔽' },
  { value: 'destroyed', label: '已销毁' },
  { value: 'deleted', label: '已删除' },
]

// 通知类型（7 类，接口文档 1.4）
export const notificationType = [
  { value: 'comment', label: '评论' },
  { value: 'reply', label: '回复' },
  { value: 'like', label: '点赞' },
  { value: 'favorite', label: '收藏' },
  { value: 'audit', label: '审核' },
  { value: 'report', label: '举报' },
  { value: 'system', label: '系统' },
]

// 审核优先级 / 处置结果 / 审核来源 / 举报状态 / 审核任务状态 / 账号状态 / 角色（接口文档 1.4、数据库设计 §三）
export const auditPriority = [
  { value: 'low', label: '低' },
  { value: 'medium', label: '中' },
  { value: 'high', label: '高' },
  { value: 'urgent', label: '紧急' },
]

export const auditResult = [
  { value: 'pass', label: '通过' },
  { value: 'limit', label: '限流' },
  { value: 'block', label: '屏蔽' },
  { value: 'ban', label: '封号' },
]

export const auditSource = [
  { value: 'word', label: '敏感词' },
  { value: 'report', label: '举报' },
  { value: 'ai', label: 'AI 识别' },
]

export const reportStatus = [
  { value: 'pending', label: '待处理' },
  { value: 'processing', label: '处理中' },
  { value: 'valid', label: '有效' },
  { value: 'invalid', label: '无效' },
  { value: 'duplicate', label: '重复' },
]

export const auditTaskStatus = [
  { value: 'pending', label: '待处理' },
  { value: 'processing', label: '处理中' },
  { value: 'done', label: '已完成' },
]

export const userStatus = [
  { value: 'normal', label: '正常' },
  { value: 'muted', label: '禁言' },
  { value: 'limited', label: '限流' },
  { value: 'banned', label: '封禁' },
]

export const roles = [
  { value: 'user', label: '普通用户' },
  { value: 'auditor', label: '审核员' },
  { value: 'admin', label: '管理员' },
]

// 按码值查中文名，找不到时原样返回（未知值兜底，避免页面出现空白）
export function labelOf(list, value) {
  return list.find((item) => item.value === value)?.label ?? value
}
