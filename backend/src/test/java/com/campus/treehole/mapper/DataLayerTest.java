package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.AuditTask;
import com.campus.treehole.entity.AiLabel;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.entity.Comment;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.entity.Notification;
import com.campus.treehole.entity.OperationLog;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostImage;
import com.campus.treehole.entity.Report;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.AuditPriority;
import com.campus.treehole.enums.AuditResult;
import com.campus.treehole.enums.AuditSource;
import com.campus.treehole.enums.EmotionTag;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.NotificationType;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.enums.ReportReason;
import com.campus.treehole.enums.ReportStatus;
import com.campus.treehole.enums.UserRole;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.enums.WordAction;
import com.campus.treehole.enums.WordCategory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据层验证 —— 13 个实体 × 13 个枚举 × 13 个 Mapper 的映射正确性。
 *
 * <p><b>为什么必须做这个测试</b>：编译通过<b>不代表</b>实体与表结构映射正确。
 * 以下问题都只会在运行时暴露，且报错信息往往不直观：
 * <ul>
 *   <li>{@code TINYINT(1)} ↔ {@code Boolean} 的转换（{@code exif_stripped}、{@code is_read}）</li>
 *   <li>{@code snake_case} 列名 ↔ {@code camelCase} 字段的自动映射是否生效</li>
 *   <li>{@code DATETIME(3)} ↔ {@code LocalDateTime}、{@code DECIMAL} ↔ {@code BigDecimal}</li>
 *   <li>逻辑删除 {@code @TableLogic} 是否真的给查询追加了 {@code deleted_at IS NULL}</li>
 *   <li>唯一索引冲突是否真的抛 {@code DuplicateKeyException}（幂等实现的前提）</li>
 * </ul>
 *
 * <p><b>运行前提</b>：MySQL 与 Redis 已启动（会加载完整 Spring 上下文并执行 schema/seed）。
 *
 * <p><b>事务隔离</b>：类上加 {@code @Transactional}，每个测试方法结束自动回滚，
 * <b>不会污染 seed 数据</b>，可反复运行。
 *
 * <p><b>运行方式</b>：{@code mvn test -Dtest=DataLayerTest}
 */
@SpringBootTest
@Transactional
class DataLayerTest {

    @Autowired private UserMapper userMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private PostImageMapper postImageMapper;
    @Autowired private CommentMapper commentMapper;
    @Autowired private LikeRecordMapper likeRecordMapper;
    @Autowired private ReportMapper reportMapper;
    @Autowired private AuditTaskMapper auditTaskMapper;
    @Autowired private SensitiveWordMapper sensitiveWordMapper;
    @Autowired private AiLabelMapper aiLabelMapper;
    @Autowired private AiReplyMapper aiReplyMapper;
    @Autowired private NotificationMapper notificationMapper;
    @Autowired private OperationLogMapper operationLogMapper;

    // ==================================================================================
    //  一、Mapper 是否都成功注册为 Bean
    // ==================================================================================

    @Test
    @DisplayName("13 个 Mapper 全部注册成功")
    void allMappersRegistered() {
        assertNotNull(userMapper);
        assertNotNull(identityMapper);
        assertNotNull(postMapper);
        assertNotNull(postImageMapper);
        assertNotNull(commentMapper);
        assertNotNull(likeRecordMapper);
        assertNotNull(reportMapper);
        assertNotNull(auditTaskMapper);
        assertNotNull(sensitiveWordMapper);
        assertNotNull(aiLabelMapper);
        assertNotNull(aiReplyMapper);
        assertNotNull(notificationMapper);
        assertNotNull(operationLogMapper);
        System.out.println("[mapper] 13 个 Mapper 全部注入成功");
    }

    // ==================================================================================
    //  二、枚举与《数据库设计.md》第三节逐字对齐
    // ==================================================================================

    @Test
    @DisplayName("枚举取值与《数据库设计.md》第三节完全一致")
    void enumValuesMatchDatabaseDesign() {
        // user.role
        assertEquals(3, UserRole.values().length);
        assertEquals("user", UserRole.USER.getCode());
        assertEquals("auditor", UserRole.AUDITOR.getCode());
        assertEquals("admin", UserRole.ADMIN.getCode());

        // user.status
        assertEquals(4, UserStatus.values().length);
        assertEquals("normal", UserStatus.NORMAL.getCode());
        assertEquals("banned", UserStatus.BANNED.getCode());

        // anonymous_identity.scope
        assertEquals(2, IdentityScope.values().length);
        assertEquals("post", IdentityScope.POST.getCode());
        assertEquals("daily", IdentityScope.DAILY.getCode());

        // post.status（7 个）
        assertEquals(7, PostStatus.values().length);
        assertEquals("self_only", PostStatus.SELF_ONLY.getCode());
        assertEquals("destroyed", PostStatus.DESTROYED.getCode());

        // post.emotion_tag（10 类）
        assertEquals(10, EmotionTag.values().length);
        assertEquals("confess", EmotionTag.CONFESS.getCode());
        assertEquals("slack", EmotionTag.SLACK.getCode());

        // report.reason_code（9 类）
        assertEquals(9, ReportReason.values().length);
        assertEquals("bullying", ReportReason.BULLYING.getCode());
        assertEquals("self_harm", ReportReason.SELF_HARM.getCode());

        // report.status
        assertEquals(5, ReportStatus.values().length);
        assertEquals("duplicate", ReportStatus.DUPLICATE.getCode());

        // audit_task.source / priority / result
        assertEquals(3, AuditSource.values().length);
        assertEquals("word", AuditSource.WORD.getCode());
        assertEquals(4, AuditPriority.values().length);
        assertEquals("urgent", AuditPriority.URGENT.getCode());
        assertEquals(4, AuditResult.values().length);
        assertEquals("ban", AuditResult.BAN.getCode());

        // sensitive_word.match_type 无独立枚举（exact/contains/regex 在 Service 层校验）;
        // category / action 有枚举
        assertEquals(7, WordCategory.values().length);
        assertEquals("self_harm", WordCategory.SELF_HARM.getCode());
        assertEquals(4, WordAction.values().length);
        assertEquals("intercept", WordAction.INTERCEPT.getCode());
        assertEquals("reject", WordAction.REJECT.getCode());

        // notification.type
        assertEquals(7, NotificationType.values().length);
        assertEquals("favorite", NotificationType.FAVORITE.getCode());

        System.out.println("[enum] 全部枚举取值与《数据库设计.md》第三节一致");
    }

    @Test
    @DisplayName("枚举 code ↔ 枚举 往返转换正确")
    void enumRoundTrip() {
        for (UserRole v : UserRole.values()) {
            assertEquals(v, UserRole.fromCode(v.getCode()));
        }
        for (PostStatus v : PostStatus.values()) {
            assertEquals(v, PostStatus.fromCode(v.getCode()));
        }
        for (EmotionTag v : EmotionTag.values()) {
            assertEquals(v, EmotionTag.fromCode(v.getCode()));
        }
        for (ReportReason v : ReportReason.values()) {
            assertEquals(v, ReportReason.fromCode(v.getCode()));
        }
        for (WordAction v : WordAction.values()) {
            assertEquals(v, WordAction.fromCode(v.getCode()));
        }
        // 无法识别时返回 null 而不是抛异常（容错历史数据）
        assertEquals(null, UserRole.fromCode("不存在的角色"));
        System.out.println("[enum] code ↔ 枚举 往返转换全部正确");
    }

    @Test
    @DisplayName("枚举内置的业务辅助方法正确")
    void enumHelperMethods() {
        // 权限：admin 包含 auditor
        assertTrue(UserRole.ADMIN.isAuditorOrAbove());
        assertTrue(UserRole.AUDITOR.isAuditorOrAbove());
        assertFalse(UserRole.USER.isAuditorOrAbove());

        // ⭐ TTL 豁免：审核中与已屏蔽必须排除在销毁扫描外
        assertTrue(PostStatus.PENDING.isTtlExempt());
        assertTrue(PostStatus.BLOCKED.isTtlExempt());
        assertFalse(PostStatus.PUBLISHED.isTtlExempt());

        // ⭐ 公开可见只有 published
        assertTrue(PostStatus.PUBLISHED.isPubliclyVisible());
        assertFalse(PostStatus.SELF_ONLY.isPubliclyVisible());

        // ⭐ 四档动作严重度：reject > intercept > replace > log
        assertEquals(WordAction.REJECT, WordAction.moreSevere(WordAction.REPLACE, WordAction.REJECT));
        assertEquals(WordAction.INTERCEPT, WordAction.moreSevere(WordAction.LOG, WordAction.INTERCEPT));
        assertTrue(WordAction.REJECT.getSeverity() > WordAction.INTERCEPT.getSeverity());
        assertTrue(WordAction.INTERCEPT.getSeverity() > WordAction.REPLACE.getSeverity());

        // ⭐ 审核优先级排序常量（供 SQL 的 FIELD() 使用）
        String[] order = AuditPriority.codesInOrder();
        assertEquals("urgent", order[0]);
        assertEquals("high", order[1]);
        assertEquals("medium", order[2]);
        assertEquals("low", order[3]);
        assertTrue(AuditPriority.URGENT.getWeight() > AuditPriority.LOW.getWeight());

        // 举报理由 → 默认优先级
        assertEquals(AuditPriority.URGENT, ReportReason.BULLYING.getDefaultPriority());
        assertEquals(AuditPriority.MEDIUM, ReportReason.AD.getDefaultPriority());
        assertTrue(ReportReason.SELF_HARM.isHighRisk());
        assertTrue(ReportReason.SELF_HARM.triggersCrisisIntervention());
        assertFalse(ReportReason.AD.isHighRisk());

        // 负面情绪决定是否触发 AI 暖心回复
        assertTrue(EmotionTag.ANXIOUS.isNegative());
        assertTrue(EmotionTag.HELP.isNegative());
        assertFalse(EmotionTag.HAPPY.isNegative());

        // 审核结果通知不可被用户关闭（合规要求）
        assertFalse(NotificationType.AUDIT.isUserDisableable());
        assertTrue(NotificationType.LIKE.isUserDisableable());

        System.out.println("[enum] 业务辅助方法全部正确（含 TTL 豁免、动作严重度、优先级排序常量）");
    }

    // ==================================================================================
    //  三、真实 CRUD —— 验证实体与表结构映射
    // ==================================================================================

    @Test
    @DisplayName("Post 全字段写入读回一致（重点验证 TINYINT→Boolean 与时间精度）")
    void postCrudRoundTrip() {
        Post post = new Post();
        post.setSchool("数据层测试大学");
        post.setAnonymousIdentityId(1001L);          // 复用 seed 里的身份，仅作逻辑外键
        post.setContent("数据层映射验证：中文 + emoji 😭 + 特殊符号 <>&\"'");
        post.setEmotionTag(EmotionTag.ANXIOUS.getCode());
        post.setStatus(PostStatus.PUBLISHED.getCode());
        post.setTtlSeconds(3600);
        post.setDestroyAt(LocalDateTime.now().plusHours(1));
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setFavoriteCount(0);
        post.setReportCount(0);
        post.setIpRegion("江西");

        assertEquals(1, postMapper.insert(post));
        assertNotNull(post.getId(), "自增主键应回填");

        Post read = postMapper.selectById(post.getId());
        assertNotNull(read);
        assertEquals("数据层测试大学", read.getSchool());
        assertEquals("数据层映射验证：中文 + emoji 😭 + 特殊符号 <>&\"'", read.getContent(),
                "中文与 emoji 应原样读回（验证 utf8mb4 与字符集链路）");
        assertEquals(EmotionTag.ANXIOUS.getCode(), read.getEmotionTag());
        assertEquals(3600, read.getTtlSeconds());
        assertEquals("江西", read.getIpRegion());
        assertNotNull(read.getCreatedAt(), "created_at 应有数据库默认值");
        assertEquals(null, read.getDestroyedAt(), "destroyed_at 初始应为 NULL");

        // ⭐ 条件更新验证幂等判据（TTL 销毁的核心写法）
        int first = postMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Post>()
                        .eq(Post::getId, post.getId())
                        .isNull(Post::getDestroyedAt)
                        .set(Post::getStatus, PostStatus.DESTROYED.getCode())
                        .set(Post::getDestroyedAt, LocalDateTime.now()));
        assertEquals(1, first, "首次销毁应影响 1 行");

        int second = postMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Post>()
                        .eq(Post::getId, post.getId())
                        .isNull(Post::getDestroyedAt)
                        .set(Post::getStatus, PostStatus.DESTROYED.getCode())
                        .set(Post::getDestroyedAt, LocalDateTime.now()));
        assertEquals(0, second, "⭐ 重复销毁必须影响 0 行（幂等判据生效，T-TTL-004）");

        System.out.println("[post] 全字段往返一致；TTL 幂等判据生效（首次 rows=1，重复 rows=0）");
    }

    @Test
    @DisplayName("PostImage 的 TINYINT(1) ↔ Boolean 映射正确（EXIF 标记）")
    void postImageBooleanMapping() {
        PostImage img = new PostImage();
        img.setPostId(1001L);
        img.setUrl("/uploads/test/exif.jpg");
        img.setThumbUrl("/uploads/test/exif_thumb.jpg");
        img.setSizeBytes(123456);
        img.setMimeType("image/jpeg");
        img.setExifStripped(true);
        img.setSortOrder(0);

        assertEquals(1, postImageMapper.insert(img));

        PostImage read = postImageMapper.selectById(img.getId());
        assertNotNull(read);
        assertTrue(read.getExifStripped(), "⭐ exif_stripped 应为 true（TINYINT(1) ↔ Boolean 映射）");
        assertEquals("image/jpeg", read.getMimeType());
        assertEquals(123456, read.getSizeBytes());
        System.out.println("[post_image] TINYINT(1) ↔ Boolean 映射正确，exif_stripped=" + read.getExifStripped());
    }

    @Test
    @DisplayName("Notification 的 isRead Boolean 映射与归属查询")
    void notificationBooleanMapping() {
        Notification n = new Notification();
        n.setUserId(1001L);
        n.setType(NotificationType.LIKE.getCode());
        n.setTitle("5 人赞了你的树洞");
        n.setContent("点赞必须聚合，且不含对方身份");
        n.setTargetType("post");
        n.setTargetId(1001L);
        n.setIsRead(false);

        assertEquals(1, notificationMapper.insert(n));

        Notification read = notificationMapper.selectById(n.getId());
        assertNotNull(read);
        assertFalse(read.getIsRead(), "is_read 应为 false");

        // 未读数统计
        Long unread = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, 1001L)
                .eq(Notification::getIsRead, false));
        assertNotNull(unread);
        assertTrue(unread >= 1);
        System.out.println("[notification] Boolean 映射正确，未读数查询=" + unread);
    }

    @Test
    @DisplayName("Comment 逻辑删除：删除后查询自动过滤（@TableLogic 生效）")
    void commentLogicDelete() {
        Comment c = new Comment();
        c.setPostId(1001L);
        c.setParentId(null);
        c.setAnonymousIdentityId(2001L);
        c.setContent("逻辑删除验证评论");
        c.setStatus(PostStatus.PUBLISHED.getCode());
        assertEquals(1, commentMapper.insert(c));

        Long before = commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getId, c.getId()));
        assertEquals(1L, before, "插入后应能查到");

        commentMapper.deleteById(c.getId());

        // ⭐ @TableLogic 应让普通查询自动追加 deleted_at IS NULL
        Long after = commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getId, c.getId()));
        assertEquals(0L, after, "⭐ 逻辑删除后查询应查不到（@TableLogic 生效）");

        Comment gone = commentMapper.selectById(c.getId());
        assertEquals(null, gone, "selectById 也应被逻辑删除过滤");
        System.out.println("[comment] @TableLogic 逻辑删除生效：删除后查询结果 1 → 0");
    }

    // ==================================================================================
    //  四、唯一索引是否真的生效（幂等实现的前提）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 唯一索引真会抛 DuplicateKeyException（防重复点赞的前提）")
    void uniqueIndexThrowsOnDuplicateLike() {
        LikeRecord first = new LikeRecord();
        first.setUserId(9001L);
        first.setTargetType("post");
        first.setTargetId(1001L);
        first.setType("like");
        assertEquals(1, likeRecordMapper.insert(first));

        LikeRecord dup = new LikeRecord();
        dup.setUserId(9001L);
        dup.setTargetType("post");
        dup.setTargetId(1001L);
        dup.setType("like");

        // ⭐ 幂等实现依赖这个异常：Service 层捕获后返回"已点赞"而非报错
        assertThrows(DuplicateKeyException.class, () -> likeRecordMapper.insert(dup),
                "uk_user_target_type 应拦住重复点赞");

        // 换个 type（favorite）应能插入成功 —— 证明唯一键包含 type 维度
        LikeRecord fav = new LikeRecord();
        fav.setUserId(9001L);
        fav.setTargetType("post");
        fav.setTargetId(1001L);
        fav.setType("favorite");
        assertEquals(1, likeRecordMapper.insert(fav), "同一用户对同一帖子可以既点赞又收藏");

        System.out.println("[like_record] ⭐ 唯一索引生效：重复点赞被拦，点赞+收藏可共存");
    }

    @Test
    @DisplayName("⭐ 匿名身份 uk_post_user：同贴同人只能有一个身份")
    void uniqueIndexOnIdentity() {
        AnonymousIdentity id1 = new AnonymousIdentity();
        id1.setUserId(9002L);
        id1.setPostId(9999L);
        id1.setDisplayName("测试昵称甲");
        id1.setAvatarSeed("seed-a");
        id1.setScope(IdentityScope.POST.getCode());
        assertEquals(1, identityMapper.insert(id1));

        // 同一 (post_id, user_id) 再插 → 应被 uk_post_user 拦住
        AnonymousIdentity dup = new AnonymousIdentity();
        dup.setUserId(9002L);
        dup.setPostId(9999L);
        dup.setDisplayName("测试昵称乙");       // 换个昵称也不行，因为 user+post 已存在
        dup.setAvatarSeed("seed-b");
        dup.setScope(IdentityScope.POST.getCode());
        assertThrows(DuplicateKeyException.class, () -> identityMapper.insert(dup),
                "uk_post_user 应保证同贴内同一用户身份稳定");

        System.out.println("[anonymous_identity] ⭐ uk_post_user 生效：同贴同人只有一个身份（贴内稳定）");
    }

    @Test
    @DisplayName("⭐ 审核任务 uk_target_source：同一内容同一来源只一个任务（举报合并前提）")
    void uniqueIndexOnAuditTask() {
        AuditTask t1 = new AuditTask();
        t1.setTargetType("post");
        t1.setTargetId(8888L);
        t1.setSource(AuditSource.REPORT.getCode());
        t1.setPriority(ReportReason.BULLYING.getDefaultPriority().getCode());
        t1.setStatus("pending");
        assertEquals(1, auditTaskMapper.insert(t1));

        AuditTask dup = new AuditTask();
        dup.setTargetType("post");
        dup.setTargetId(8888L);
        dup.setSource(AuditSource.REPORT.getCode());
        dup.setPriority(AuditPriority.LOW.getCode());
        dup.setStatus("pending");
        assertThrows(DuplicateKeyException.class, () -> auditTaskMapper.insert(dup),
                "uk_target_source 应拦住同内容同来源的重复任务");

        // ⭐ 换 source 可以共存：同一帖子既能因举报进队列，也能因敏感词进队列
        AuditTask wordTask = new AuditTask();
        wordTask.setTargetType("post");
        wordTask.setTargetId(8888L);
        wordTask.setSource(AuditSource.WORD.getCode());
        wordTask.setPriority(AuditPriority.HIGH.getCode());
        wordTask.setStatus("pending");
        assertEquals(1, auditTaskMapper.insert(wordTask),
                "同一内容不同来源可各有一个任务");

        System.out.println("[audit_task] ⭐ uk_target_source 生效：举报合并有索引依据（5 人举报只 1 任务）");
    }

    // ==================================================================================
    //  五、其余实体的基本映射
    // ==================================================================================

    @Test
    @DisplayName("AuditTask 条件更新：并发处置只有一人成功（乐观锁）")
    void auditTaskConditionalUpdate() {
        AuditTask task = new AuditTask();
        task.setTargetType("post");
        task.setTargetId(7777L);
        task.setSource(AuditSource.WORD.getCode());
        task.setPriority(AuditPriority.URGENT.getCode());
        task.setStatus("pending");
        assertEquals(1, auditTaskMapper.insert(task));

        // 审核员 A 处置成功
        int byA = auditTaskMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AuditTask>()
                        .eq(AuditTask::getId, task.getId())
                        .ne(AuditTask::getStatus, "done")
                        .set(AuditTask::getStatus, "done")
                        .set(AuditTask::getResult, AuditResult.BLOCK.getCode())
                        .set(AuditTask::getReason, "含人身攻击内容"));
        assertEquals(1, byA, "第一个审核员应处置成功");

        // 审核员 B 同时点处置 → 应影响 0 行（Service 层据此返回 20006）
        int byB = auditTaskMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<AuditTask>()
                        .eq(AuditTask::getId, task.getId())
                        .ne(AuditTask::getStatus, "done")
                        .set(AuditTask::getStatus, "done")
                        .set(AuditTask::getResult, AuditResult.PASS.getCode())
                        .set(AuditTask::getReason, "误报"));
        assertEquals(0, byB, "⭐ 第二个审核员必须影响 0 行（对应 20006 AUDIT_TASK_HANDLED）");

        AuditTask after = auditTaskMapper.selectById(task.getId());
        assertEquals(AuditResult.BLOCK.getCode(), after.getResult(), "结果应保留第一个审核员的处置");
        System.out.println("[audit_task] ⭐ 乐观锁生效：并发处置只有一人成功（rows 1 → 0）");
    }

    @Test
    @DisplayName("Report / SensitiveWord / AiLabel / OperationLog / User / AnonymousIdentity / AiReply 基本映射")
    void otherEntitiesMapping() {
        // Report —— 含 JSON 字段与时间字段
        Report r = new Report();
        r.setReporterId(9003L);
        r.setTargetType("post");
        r.setTargetId(1001L);
        r.setReasonCode(ReportReason.BULLYING.getCode());
        r.setReasonDetail("详细说明");
        r.setStatus(ReportStatus.PENDING.getCode());
        assertEquals(1, reportMapper.insert(r));
        Report rr = reportMapper.selectById(r.getId());
        assertEquals(ReportReason.BULLYING.getCode(), rr.getReasonCode());
        assertEquals(ReportStatus.PENDING.getCode(), rr.getStatus());

        // SensitiveWord —— Boolean enabled + 大整数 hitCount
        SensitiveWord w = new SensitiveWord();
        w.setWord("映射验证词");
        w.setMatchType("contains");
        w.setCategory(WordCategory.ABUSE.getCode());
        w.setAction(WordAction.INTERCEPT.getCode());
        w.setEnabled(true);
        w.setHitCount(0L);
        w.setRemark("数据层测试");
        assertEquals(1, sensitiveWordMapper.insert(w));
        SensitiveWord wr = sensitiveWordMapper.selectById(w.getId());
        assertTrue(wr.getEnabled(), "enabled Boolean 映射");
        assertEquals(0L, wr.getHitCount());
        assertEquals(WordAction.INTERCEPT.getCode(), wr.getAction());

        // AiLabel —— BigDecimal riskScore + JSON labels
        AiLabel label = new AiLabel();
        label.setTargetType("post");
        label.setTargetId(1001L);
        label.setProvider("deepseek/deepseek-flash");
        label.setRiskScore(new BigDecimal("0.9500"));
        label.setLabels("[{\"label\":\"abuse\",\"score\":0.93}]");
        label.setEmotionGuess("angry");
        label.setEmotionSource("ai");
        label.setIsFalsePositive(false);
        assertEquals(1, aiLabelMapper.insert(label));
        AiLabel lr = aiLabelMapper.selectById(label.getId());
        assertEquals(0, new BigDecimal("0.9500").compareTo(lr.getRiskScore()), "BigDecimal 精度应保持");
        assertFalse(lr.getIsFalsePositive());

        // AiReply —— 强制标识字段（法定义务）
        // ⚠️ post_id 用 7701 而非 1001：seed 里 post 1001 已有 AI 回复，
        //    而 uk_post 保证"一帖最多一条"，复用会撞唯一索引（本测试曾因此失败，
        //    恰好反证了 uk_post 生效）。post_id 是逻辑外键，无真实 FK 约束，可用任意值。
        AiReply reply = new AiReply();
        reply.setPostId(7701L);
        reply.setContent("映射验证回复");
        reply.setProvider("deepseek/deepseek-flash");
        reply.setIsAiGenerated(true);
        reply.setAiDisclosureText("本回复由 AI 生成");
        reply.setReviewStatus("pending");
        assertEquals(1, aiReplyMapper.insert(reply));
        AiReply rp = aiReplyMapper.selectById(reply.getId());
        assertTrue(rp.getIsAiGenerated(), "⭐ is_ai_generated 必须为 true");
        assertEquals("本回复由 AI 生成", rp.getAiDisclosureText());

        // OperationLog —— JSON 快照字段
        OperationLog log = new OperationLog();
        log.setOperatorId(1L);
        log.setOperatorRole(UserRole.ADMIN.getCode());
        log.setAction("BLOCK_POST");
        log.setTargetType("post");
        log.setTargetId(1001L);
        log.setReason("测试理由（强制填写）");
        log.setBeforeSnapshot("{\"status\":\"published\"}");
        log.setAfterSnapshot("{\"status\":\"blocked\"}");
        assertEquals(1, operationLogMapper.insert(log));
        OperationLog lgr = operationLogMapper.selectById(log.getId());
        // ⚠️ MySQL 的 JSON 列会**范式化**存储：{@code {"a":"b"}} 读回来变成 {@code {"a": "b"}}（冒号后加空格），
        //    键顺序也可能重排。因此这里不能做字符串精确比较 ——
        //    将来比较前后快照判断"是否有变化"时，必须先解析成对象再比，否则永远判定为"变了"。
        assertNotNull(lgr.getAfterSnapshot());
        assertTrue(lgr.getAfterSnapshot().replace(" ", "").contains("\"status\":\"blocked\""),
                "快照内容语义应正确（忽略 MySQL 的 JSON 空白范式化）");
        assertEquals(UserRole.ADMIN.getCode(), lgr.getOperatorRole());

        // AnonymousIdentity —— 日抛身份（postId 为 NULL）
        AnonymousIdentity daily = new AnonymousIdentity();
        daily.setUserId(9004L);
        daily.setPostId(null);                        // 日抛：未绑帖
        daily.setDisplayName("日抛测试昵称");
        daily.setAvatarSeed("daily-seed");
        daily.setScope(IdentityScope.DAILY.getCode());
        daily.setExpireAt(LocalDateTime.now().withHour(23).withMinute(59).withSecond(59));
        assertEquals(1, identityMapper.insert(daily));
        List<AnonymousIdentity> dailies = identityMapper.selectList(
                new LambdaQueryWrapper<AnonymousIdentity>()
                        .eq(AnonymousIdentity::getUserId, 9004L)
                        .eq(AnonymousIdentity::getScope, IdentityScope.DAILY.getCode()));
        assertEquals(1, dailies.size(), "postId 为 NULL 也应能正常查询（唯一索引不约束 NULL）");

        // User —— 只验证读 seed 数据，不插入（避免与 uk_phone 冲突）
        User seedAdmin = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getPhone, "13800000001"));
        assertNotNull(seedAdmin, "seed 里的管理员账号应存在");
        assertEquals(UserRole.ADMIN.getCode(), seedAdmin.getRole());
        assertNotNull(seedAdmin.getPasswordHash(), "BCrypt 哈希应已落库");

        System.out.println("[other] Report/SensitiveWord/AiLabel/AiReply/OperationLog/Identity/User 映射全部正确");
    }

    @Test
    @DisplayName("seed 数据可正常读取（确认数据层与 seed.sql 一致）")
    void seedDataReadable() {
        // ⚠️ 账号数**不能用总数断言**：开发期用 Knife4j 或 Postman 调试注册会往库里加账号，
        //    而本测试类没有清理职责（清理会误删开发者手工建的数据）。
        //    改为**按手机号精确校验 3 个种子账号存在** —— 同样能发现 seed.sql 执行异常，
        //    但不受调试账号干扰（本测试曾因总数断言连续假失败）。
        for (String phone : new String[]{"13800000001", "13800000002", "13800000003"}) {
            assertNotNull(userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getPhone, phone)),
                    "seed 账号缺失：" + phone + "（seed.sql 未执行成功？）");
        }
        assertTrue(userMapper.selectCount(null) >= 3L, "账号数不应少于 3 个种子账号");

        // 以下表的数量由 seed 独占，不会受调试影响，保持精确断言
        assertEquals(5L, postMapper.selectCount(null), "seed 应有 5 个帖子");
        assertEquals(5L, commentMapper.selectCount(null), "seed 应有 5 条评论");
        assertEquals(14L, sensitiveWordMapper.selectCount(null), "seed 应有 14 个敏感词");
        assertTrue(identityMapper.selectCount(null) >= 10L, "seed 应有 10 个匿名身份");

        // 四档动作在 seed 里都有覆盖
        Long logCnt = sensitiveWordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getAction, WordAction.LOG.getCode()));
        Long replaceCnt = sensitiveWordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getAction, WordAction.REPLACE.getCode()));
        Long interceptCnt = sensitiveWordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getAction, WordAction.INTERCEPT.getCode()));
        Long rejectCnt = sensitiveWordMapper.selectCount(new LambdaQueryWrapper<SensitiveWord>()
                .eq(SensitiveWord::getAction, WordAction.REJECT.getCode()));
        assertTrue(logCnt > 0 && replaceCnt > 0 && interceptCnt > 0 && rejectCnt > 0,
                "seed 应覆盖 log/replace/intercept/reject 四档动作");

        System.out.println("[seed] 3 个种子账号按手机号校验通过；帖子 5、评论 5、敏感词 14；"
                + "四档动作均有覆盖（log=" + logCnt + " replace=" + replaceCnt
                + " intercept=" + interceptCnt + " reject=" + rejectCnt + "）");
    }
}
