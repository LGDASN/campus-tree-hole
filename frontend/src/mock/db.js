// mock 内存数据库 —— 仅开发演示用（文档 4.3「后端未就绪时前端先写 Mock」）。
// 刷新页面即重置；状态与契约字段刻意一致（3.4.4 / 3.4.5 / 3.5.x / 3.1.6-3.1.8）。

const pad = (n) => String(n).padStart(2, '0')
const iso = (offsetMs) => {
  const d = new Date(Date.now() + offsetMs)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

export const schools = [{ id: 1, name: '演示大学', enabled: true, userCount: 12, postCount: 8 }]

export const me = {
  userId: 1,
  phone: '138****0001',
  school: '演示大学',
  role: 'user',
  status: 'normal',
  banUntil: null,
  banReason: null,
  postCount: 3,
  commentCount: 2,
  favoriteCount: 2,
}

const NAMES = ['今晚的橘猫', '午后的海鸥', '雨天的路灯', '困倦的剪影', '热心的玻璃杯', '安静的实验报告', '清晨的慢车', '打盹的台灯']

let seqPost = 200
let seqComment = 600
let seqIdentity = 900

function makePost({ content, emotionTag = 'none', ttl = 86400, mine = false, images = [], status = 'published', likeCount = 0, commentCount = 0, favoriteCount = 0, ageMin = 0, displayName }) {
  seqPost += 1
  const id = seqPost
  return {
    postId: id,
    id,
    displayName: displayName || (mine ? '今晚的橘猫' : NAMES[id % NAMES.length]),
    avatarSeed: `seed-${id}`,
    content,
    images,
    emotionTag,
    ipRegion: '江西',
    status,
    likeCount,
    commentCount,
    favoriteCount,
    liked: false,
    favorited: false,
    destroyAt: ttl === 0 ? null : iso(ageMin * 60000 + ttl * 1000),
    createdAt: iso(-ageMin * 60000),
    school: '演示大学',
    mine,
  }
}

export const db = {
  posts: [
    makePost({ content: '期末周真的好累，感觉快撑不住了……有人一起加油吗', emotionTag: 'anxious', likeCount: 5, commentCount: 2, favoriteCount: 1, ageMin: 5 }),
    makePost({ content: '今天食堂的糖醋排骨居然没被抢完，开心！', emotionTag: 'happy', ttl: 3600, likeCount: 2, ageMin: 40 }),
    makePost({ content: '图书馆几点关门？在线等', emotionTag: 'help', likeCount: 1, commentCount: 2, ageMin: 70 }),
    makePost({ content: '六级听力真的有人能全对吗，感觉自己在听天书', emotionTag: 'complain', likeCount: 8, commentCount: 3, ageMin: 150 }),
    makePost({ content: '谢谢你，帮我捡到校园卡的陌生人', emotionTag: 'thank', ttl: 604800, likeCount: 15, commentCount: 1, ageMin: 300 }),
    makePost({ content: '深夜赶论文，有没有一起肝的', emotionTag: 'slack', ttl: 0, likeCount: 3, ageMin: 600 }),
    makePost({ content: '今天的实验报告写得我想哭', emotionTag: 'sad', likeCount: 4, commentCount: 1, ageMin: 800 }),
    makePost({ content: '表白墙的这位同学，我也喜欢你很久了', emotionTag: 'confess', ttl: 21600, likeCount: 20, commentCount: 5, ageMin: 1000 }),
    makePost({ content: '这是我的第一条树洞（我的帖子）', emotionTag: 'none', mine: true, ageMin: 30 }),
    makePost({ content: '考试周求组队复习（我的帖子）', emotionTag: 'anxious', mine: true, likeCount: 1, ageMin: 200 }),
    makePost({ content: '这条待审中（我的帖子）', emotionTag: 'none', mine: true, status: 'pending', ageMin: 10 }),
  ],
  comments: [
    // { commentId, postId, parentId, displayName, avatarSeed, content, isAuthor, likeCount, status, mine, createdAt }
    { commentId: 601, postId: 201, parentId: null, displayName: '午后的海鸥', avatarSeed: 'gull-1', content: '抱抱，期末周大家都这样，撑过去就好了 💪', isAuthor: false, likeCount: 2, status: 'published', mine: false, createdAt: iso(-200000) },
    { commentId: 602, postId: 201, parentId: null, displayName: '雨天的路灯', avatarSeed: 'lamp-2', content: '一起加油！', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-160000) },
    { commentId: 603, postId: 201, parentId: 601, displayName: '今晚的橘猫', avatarSeed: 'cat-1', content: '回复 @午后的海鸥：谢谢你，有被安慰到', isAuthor: true, likeCount: 0, status: 'published', mine: true, createdAt: iso(-120000) },
    { commentId: 604, postId: 201, parentId: 601, displayName: '困倦的剪影', avatarSeed: 'shadow-3', content: '回复 @午后的海鸥：+1', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-80000) },
    { commentId: 605, postId: 201, parentId: 601, displayName: '热心的玻璃杯', avatarSeed: 'cup-4', content: '回复 @午后的海鸥：这条要展开更多才看得到', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-40000) },
    { commentId: 609, postId: 201, parentId: 601, displayName: '清晨的慢车', avatarSeed: 'train-7', content: '回复 @午后的海鸥：第四条回复，展开更多可见', isAuthor: false, likeCount: 0, status: 'published', mine: false, createdAt: iso(-20000) },
    { commentId: 606, postId: 203, parentId: null, displayName: '安静的实验报告', avatarSeed: 'report-5', content: '一般 22:30 闭馆，考试周 23:00', isAuthor: false, likeCount: 3, status: 'published', mine: false, createdAt: iso(-3600000) },
    { commentId: 607, postId: 203, parentId: null, displayName: '今晚的橘猫', avatarSeed: 'cat-1', content: '谢谢！', isAuthor: true, likeCount: 0, status: 'published', mine: true, createdAt: iso(-3400000) },
    { commentId: 608, postId: 209, parentId: null, displayName: '打盹的台灯', avatarSeed: 'lamp-6', content: '我的评论示例（带帖子摘要）', isAuthor: false, likeCount: 0, status: 'published', mine: true, createdAt: iso(-5000000) },
  ],
  likes: new Set(), // 存 postId 字符串，当前 mock 用户的状态
  favorites: new Set(),
  nextPostId: () => { seqPost += 1; return seqPost },
  nextCommentId: () => { seqComment += 1; return seqComment },
  nextIdentityId: () => { seqIdentity += 1; return seqIdentity },
}

export const identityNames = ['云端的鲸鱼', '深夜的纸飞机', '慢半拍的闹钟', '窗边的绿萝', '发呆的日历']

// ==================== 审核台与词库(阶段四) ====================

export const auditReasons = [
  { code: 'abuse', name: '包含人身攻击/辱骂内容' },
  { code: 'bullying', name: '包含网络霸凌/骚扰内容' },
  { code: 'porn', name: '包含色情低俗内容' },
  { code: 'ad', name: '包含广告营销内容' },
  { code: 'rumor', name: '包含虚假信息/谣言' },
  { code: 'privacy', name: '泄露他人隐私信息' },
  { code: 'politics', name: '包含违法违规内容' },
  { code: 'pointing', name: '包含指向特定个人的点名/挂人信息' },
  { code: 'other', name: '其他(请补充说明)' },
]

// mock 词库:发帖/评论检测与 /words 管理页共用这一份 —— 管理页改动立刻影响发布行为(热更新闭环演示)
export const mockWords = [
  { wordId: 1, word: '傻子', matchType: 'contains', category: 'abuse', action: 'log', enabled: true, hitCount: 3, remark: '轻度辱骂,先观察', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 2, word: '废物', matchType: 'contains', category: 'abuse', action: 'intercept', enabled: true, hitCount: 12, remark: '人身攻击,拦截待审', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 3, word: '约炮', matchType: 'contains', category: 'porn', action: 'reject', enabled: true, hitCount: 5, remark: '明显违规,直接拒绝', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
  { wordId: 4, word: '加微信', matchType: 'contains', category: 'ad', action: 'replace', enabled: true, hitCount: 8, remark: '引流话术', createdAt: iso(-86400000), updatedAt: iso(-86400000) },
]

export const mockAuditTasks = [
  { taskId: 501, targetType: 'post', targetId: 210, source: 'word', priority: 'urgent', machineScore: null, status: 'pending', deadlineAt: iso(-10 * 60000), reportCount: 0, reportReasons: [], createdAt: iso(-30 * 60000), displayName: '今晚的橘猫', contentPreview: '考试周求组队复习(含拦截词演示)', imageCount: 0, content: '考试周求组队复习,感觉自己好废物', images: [], emotionTag: 'anxious', aiLabel: null, reports: [], previousViolations: 1 },
  { taskId: 502, targetType: 'post', targetId: 208, source: 'report', priority: 'high', machineScore: null, status: 'pending', deadlineAt: iso(15 * 60000), reportCount: 3, reportReasons: ['bullying', 'abuse'], createdAt: iso(-2 * 3600000), displayName: '清晨的慢车', contentPreview: '表白墙的这位同学,我也喜欢你很久了', imageCount: 0, content: '表白墙的这位同学,我也喜欢你很久了', images: [], emotionTag: 'confess', aiLabel: null, reports: [{ reportId: 301, reasonCode: 'bullying', reasonName: '网络霸凌/骚扰', reasonDetail: '评论区持续攻击', evidenceUrls: [], createdAt: iso(-2 * 3600000) }], previousViolations: 0 },
  { taskId: 503, targetType: 'comment', targetId: 608, source: 'ai', priority: 'medium', machineScore: 0.87, status: 'pending', deadlineAt: null, reportCount: 0, reportReasons: [], createdAt: iso(-5 * 3600000), displayName: '打盹的台灯', contentPreview: '我的评论示例(带帖子摘要)', imageCount: 0, content: '我的评论示例(带帖子摘要)', images: [], emotionTag: 'none', aiLabel: { riskScore: 0.87, labels: [{ label: 'negative_emotion', score: 0.87 }], isFalsePositive: false }, reports: [], previousViolations: 0 },
]

export const mockOperationLogs = [
  { logId: 8001, operatorId: 2, operatorRole: 'auditor', action: 'BLOCK_POST', targetType: 'post', targetId: 1008, reason: '包含人身攻击内容', beforeSnapshot: { status: 'published' }, afterSnapshot: { status: 'blocked' }, createdAt: iso(-1 * 3600000) },
  { logId: 8002, operatorId: 1, operatorRole: 'admin', action: 'EDIT_WORD', targetType: 'word', targetId: 2, reason: '误伤较多,降级为 log', beforeSnapshot: { action: 'intercept' }, afterSnapshot: { action: 'log' }, createdAt: iso(-3 * 3600000) },
]

// ==================== 举报/通知/AI/用户/参数(阶段五) ====================

export const reportReasonsMock = [
  { code: 'bullying', name: '网络霸凌/骚扰', priority: 'urgent' },
  { code: 'abuse', name: '人身攻击/辱骂', priority: 'high' },
  { code: 'porn', name: '色情低俗', priority: 'high' },
  { code: 'rumor', name: '虚假信息/谣言', priority: 'high' },
  { code: 'politics', name: '涉政违法', priority: 'urgent' },
  { code: 'privacy', name: '泄露他人隐私', priority: 'urgent' },
  { code: 'self_harm', name: '自伤/自杀倾向', priority: 'urgent', crisisIntervention: true },
  { code: 'ad', name: '广告营销', priority: 'medium' },
  { code: 'other', name: '其他', priority: 'medium' },
]

export const mockReports = [] // {reportId, targetType, targetId, reasonCode, reasonName, reasonDetail, evidenceUrls, status, handleResult, handledAt, createdAt, mine}

export const mockNotifications = [
  { notificationId: 9001, type: 'like', title: '5 人赞了你的树洞', content: '', targetType: 'post', targetId: 201, isRead: false, createdAt: iso(-10 * 60000) },
  { notificationId: 9002, type: 'comment', title: '有人回复了你的树洞', content: '', targetType: 'post', targetId: 201, isRead: false, createdAt: iso(-60 * 60000) },
  { notificationId: 9003, type: 'audit', title: '你的内容已被限制展示', content: '原因：包含人身攻击内容。如有异议可提交申诉。', targetType: 'post', targetId: 1008, isRead: true, createdAt: iso(-3 * 3600000) },
]

export const mockAiLabels = [
  { labelId: 7001, targetType: 'post', targetId: 208, displayName: '清晨的慢车', contentPreview: '低价出售考研资料，加微信 xxxx', provider: 'deepseek/1.0', riskScore: 0.87, labels: [{ label: 'ad', score: 0.87 }], emotionGuess: null, emotionSource: 'user', isFalsePositive: false, createdAt: iso(-1 * 3600000) },
  { labelId: 7002, targetType: 'post', targetId: 209, displayName: '今晚的橘猫', contentPreview: '考试周求组队复习', provider: 'deepseek/1.0', riskScore: 0.21, labels: [{ label: 'negative_emotion', score: 0.21 }], emotionGuess: null, emotionSource: 'user', isFalsePositive: false, createdAt: iso(-2 * 3600000) },
]

export const mockAiConfigDefaults = {
  auditEnabled: true,
  auditThreshold: 0.7,
  auditTimeoutMs: 5000,
  autoBlockEnabled: true,
  autoBlockThreshold: 0.9,
  replyEnabled: true,
  replyTimeoutMs: 8000,
  replyDailyLimit: 200,
  provider: 'deepseek/1.0',
  apiKeyConfigured: false,
  fallbackTemplates: ['看到你的分享了，希望你能好受一些。', '谢谢你愿意说出来，我们都在。'],
}

// 运行中的配置（管理端 PUT 会改它）；「恢复默认」用上面的快照
export const mockAiConfig = { ...mockAiConfigDefaults, fallbackTemplates: [...mockAiConfigDefaults.fallbackTemplates] }

// AI 暖心回复（用于 AI 配置页的真实统计聚合）
export const mockAiReplies = [
  { replyId: 1, postId: 201, createdAt: iso(-2 * 3600000) },
  { replyId: 2, postId: 207, createdAt: iso(-30 * 3600000) },
]

export const mockUsers = [
  { userId: 1, phone: '138****0001', school: '演示大学', role: 'admin', status: 'normal', banUntil: null, banReason: null, postCount: 3, violationCount: 0, createdAt: iso(-30 * 86400000) },
  { userId: 3, phone: '138****0003', school: '演示大学', role: 'user', status: 'normal', banUntil: null, banReason: null, postCount: 5, violationCount: 1, createdAt: iso(-20 * 86400000) },
  { userId: 4, phone: '139****5053', school: '演示大学', role: 'user', status: 'muted', banUntil: iso(3 * 86400000), banReason: '多次发布人身攻击内容', postCount: 1, violationCount: 2, createdAt: iso(-2 * 86400000) },
]

export const mockParamsDefaults = {
  ttlOptions: [3600, 21600, 86400, 604800, 0],
  defaultTtl: 86400,
  postRateLimit: { perHour: 10, perDay: 30 },
  commentRateLimit: { perHour: 30 },
  reportRateLimit: { perHour: 30 },
  searchRateLimit: { perMinute: 30 },
  uploadRateLimit: { perHour: 30 },
  regenerateLimit: { perMinute: 20 },
  aiAuditThreshold: 0.7,
}

// 运行中的参数（管理端 PUT 会改它）；「恢复默认」用上面的快照
export const mockParams = JSON.parse(JSON.stringify(mockParamsDefaults))
