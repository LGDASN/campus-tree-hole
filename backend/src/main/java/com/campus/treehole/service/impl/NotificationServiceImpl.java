package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.NotificationResponse;
import com.campus.treehole.entity.Notification;
import com.campus.treehole.enums.NotificationType;
import com.campus.treehole.entity.LikeRecord;
import com.campus.treehole.mapper.LikeRecordMapper;
import com.campus.treehole.service.AuthService;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.mapper.NotificationMapper;
import com.campus.treehole.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 通知服务实现（《接口文档.md》3.7）。
 *
 * <p><b>⭐⭐ 本类不注入任何"取昵称"的依赖</b>（{@code AnonymousIdentityMapper} / {@code UserMapper}）——
 * 这是刻意的：<b>通知里根本不需要对方是谁</b>。
 * 拿不到昵称表，就写不出「今晚的橘猫回复了你」这种文案。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationMapper notificationMapper;

    /**
     * ⭐⭐ 通过 {@code AuthService} 的**受控反查入口**取收件人，
     * 而不是自己注入 identity/user 表 —— 本类仍然**没有能力**查到昵称。
     */
    private final AuthService authService;
    private final LikeRecordMapper likeRecordMapper;

    private static final int DEFAULT_SIZE = 10;
    private static final int MAX_SIZE = 50;

    // ==================================================================================
    //  3.7.1 通知列表
    // ==================================================================================

    @Override
    public CursorResult<NotificationResponse> listNotifications(Long userId, String type,
                                                                Long cursor, Integer size) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        String typeCode = normalizeType(type);
        int pageSize = normalizeSize(size);
        Long cursorId = normalizeCursor(cursor);

        LambdaQueryWrapper<Notification> wrapper = new LambdaQueryWrapper<Notification>()
                // ⭐⭐ 只查自己的：user_id 来自登录态，绝不接受客户端传入
                //    （否则任何人能翻别人的通知 —— 那等于看到"谁在什么时候干了什么"）
                .eq(Notification::getUserId, userId);
        if (typeCode != null) {
            wrapper.eq(Notification::getType, typeCode);
        }
        if (cursorId != null) {
            wrapper.lt(Notification::getId, cursorId);
        }
        // 按时间倒序 = 按 id 倒序（id 自增单调，等价且能走主键索引）
        wrapper.orderByDesc(Notification::getId);
        wrapper.last("LIMIT " + (pageSize + 1));

        List<Notification> notifications = notificationMapper.selectList(wrapper);
        if (notifications.isEmpty()) {
            return CursorResult.empty();
        }

        List<NotificationResponse> items = new ArrayList<>(notifications.size());
        for (Notification n : notifications) {
            NotificationResponse item = new NotificationResponse();
            item.setNotificationId(n.getId());
            item.setType(n.getType());
            // ⭐⭐ title/content 原样返回：它们由写入方生成，且**已约定不含任何对方身份**
            //    （见 NotificationType 的类注释与 NotificationResponse 的说明）。
            //    ⚠️ 千万不要在这里"顺手"把昵称拼进标题 —— 那是本模块最危险的一行代码。
            item.setTitle(n.getTitle());
            item.setContent(n.getContent() == null ? "" : n.getContent());
            item.setTargetType(n.getTargetType());
            item.setTargetId(n.getTargetId());
            item.setIsRead(n.getIsRead());
            item.setCreatedAt(n.getCreatedAt());
            items.add(item);
        }
        return CursorResult.of(items, pageSize, NotificationResponse::getNotificationId);
    }

    // ==================================================================================
    //  3.7.2 未读数量
    // ==================================================================================

    @Override
    public long countUnread(Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        // ⭐ 一条 COUNT(*)，命中 idx_user_read_created(user_id, is_read, created_at)
        Long count = notificationMapper.selectCount(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false));
        return count == null ? 0L : count;
    }

    // ==================================================================================
    //  参数校验
    // ==================================================================================

    /** 校验类型筛选；非法一律报错（静默忽略会让用户以为"我的通知里就这些"） */
    private String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        String v = type.trim();
        if (NotificationType.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "type 取值非法：" + v + "（可选 comment/reply/like/favorite/audit/report/system）");
        }
        return v;
    }

    private int normalizeSize(Integer size) {
        if (size == null) {
            return DEFAULT_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > MAX_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + MAX_SIZE);
        }
        return size;
    }

    private Long normalizeCursor(Long cursor) {
        if (cursor == null) {
            return null;
        }
        if (cursor <= 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "cursor 必须为正整数");
        }
        return cursor;
    }
    // ==================================================================================
    //  写入侧：聚合通知（阶段五任务 11）
    // ==================================================================================

    /**
     * 点赞通知（聚合）。
     *
     * <p><b>⭐⭐⭐ 聚合的实现方式：标题里的数字取自「权威计数」，而不是自己累加</b>
     * <ol>
     *   <li>查 {@code like_record} 里该帖子的实际点赞数 → N（<b>这是唯一事实源</b>）</li>
     *   <li>找该用户的**未读**点赞通知：
     *       有 → 把标题更新为「N 人赞了你的树洞」；没有 → 新建一条</li>
     * </ol>
     *
     * <p><b>为什么不"把标题里的数字 +1"</b>：
     * 那需要解析字符串（脆弱），或者加一列存计数（表结构变更）。
     * 而<b>点赞数本来就在 {@code like_record} 里有权威值</b> ——
     * 直接读它，永远不会有"标题写着 5 人、实际 6 人"的偏差。
     *
     * <p><b>⚠️ 为什么"已读"的通知不更新、而是新建</b>：
     * 用户已经看过"5 人赞了你的树洞"，若第 6 个赞把这条已读通知改回未读，
     * 用户会看到一条**内容变了的历史通知**，很困惑。
     * 新建一条未读通知既保留了历史，又能正常亮起角标。
     */
    @Override
    public void notifyLike(Long postId, Long likerId) {
        try {
            Long authorId = authService.ownerIdOfPost(postId);
            if (authorId == null || authorId.equals(likerId)) {
                return;   // ⭐ 不给自己发通知
            }
            long likers = countLikes(postId, "like");
            String title = likers <= 1 ? "有人赞了你的树洞" : likers + " 人赞了你的树洞";
            upsertAggregated(authorId, "like", title, postId);
        } catch (Exception e) {
            // ⭐ 通知是"附赠动作"：失败绝不能影响点赞本身
            log.warn("[通知] 点赞通知写入失败（不影响点赞）：postId={}, 原因={}", postId, e.getMessage());
        }
    }

    /** 收藏通知（聚合）—— 与点赞同构 */
    @Override
    public void notifyFavorite(Long postId, Long favoriterId) {
        try {
            Long authorId = authService.ownerIdOfPost(postId);
            if (authorId == null || authorId.equals(favoriterId)) {
                return;
            }
            long favoriters = countLikes(postId, "favorite");
            String title = favoriters <= 1 ? "有人收藏了你的树洞" : favoriters + " 人收藏了你的树洞";
            upsertAggregated(authorId, "favorite", title, postId);
        } catch (Exception e) {
            log.warn("[通知] 收藏通知写入失败（不影响收藏）：postId={}, 原因={}", postId, e.getMessage());
        }
    }

    /**
     * 评论 / 回复通知（不聚合）。
     *
     * <p><b>⭐ 收件人判断</b>：
     * <ul>
     *   <li>直接评论帖子 → 通知<b>帖子作者</b></li>
     *   <li>回复某条评论 → 通知<b>被回复评论的作者</b>（他更需要知道有人接话）</li>
     * </ul>
     * 两种情况都跳过"自己通知自己"。
     */
    @Override
    public void notifyComment(Long postId, Long commentId, Long parentCommentId, Long commenterId) {
        try {
            Long recipientId;
            String title;
            String targetType = "post";
            Long targetId = postId;
            if (parentCommentId != null) {
                recipientId = authService.ownerIdOfComment(parentCommentId);
                title = "有人回复了你的评论";
                targetType = "comment";
                targetId = parentCommentId;
            } else {
                recipientId = authService.ownerIdOfPost(postId);
                title = "有人回复了你的树洞";
            }
            if (recipientId == null || recipientId.equals(commenterId)) {
                return;
            }

            Notification n = new Notification();
            n.setUserId(recipientId);
            n.setType("comment");
            // ⭐⭐ 文案里**没有任何身份**：不给昵称、不给评论内容摘要 ——
            //    通知是最容易被忽略的泄露通道
            n.setTitle(title);
            n.setContent("");
            n.setTargetType(targetType);
            n.setTargetId(targetId);
            n.setIsRead(false);
            notificationMapper.insert(n);
            log.debug("[通知] 评论通知已写入：to={}, 评论={}", recipientId, commentId);
        } catch (Exception e) {
            log.warn("[通知] 评论通知写入失败（不影响评论）：postId={}, 原因={}", postId, e.getMessage());
        }
    }

    /**
     * 聚合通知的"有则更新、无则新建"。
     *
     * <p><b>⚠️ 只找"未读"的那条</b>：已读通知是新事件的"历史"，不该被改写。
     *
     * <p><b>⚠️ 已知的并发窗口</b>：两个点赞同时到达、且当时**没有任何未读通知**时，
     * 两边都会插入 → 产生两条未读聚合通知。这里接受这个窗口：
     * <ul>
     *   <li>标题取自权威计数，<b>数字仍然不会错</b>（只是多一条通知）</li>
     *   <li>用户读掉其中一条后，后续点赞会合并到另一条上</li>
     *   <li>要彻底消除需要给 {@code notification} 加"聚合键"唯一索引 ——
     *       那是表结构变更，本次未做（已在接口文档记录）</li>
     * </ul>
     */
    private void upsertAggregated(Long userId, String type, String title, Long postId) {
        Notification existing = notificationMapper.selectOne(new LambdaQueryWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getType, type)
                .eq(Notification::getTargetType, "post")
                .eq(Notification::getTargetId, postId)
                .eq(Notification::getIsRead, false)
                .orderByDesc(Notification::getId)
                .last("LIMIT 1"));
        if (existing != null) {
            notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                    .eq(Notification::getId, existing.getId())
                    .set(Notification::getTitle, title));
            return;
        }
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type);
        n.setTitle(title);
        // ⭐ 聚合通知只给标题（文档 3.7.1：点赞/收藏类 content 为空）
        n.setContent("");
        n.setTargetType("post");
        n.setTargetId(postId);
        n.setIsRead(false);
        notificationMapper.insert(n);
    }

    /** 统计某帖子的点赞 / 收藏数（权威计数，来自 like_record） */
    private long countLikes(Long postId, String type) {
        Long c = likeRecordMapper.selectCount(new LambdaQueryWrapper<LikeRecord>()
                .eq(LikeRecord::getTargetType, "post")
                .eq(LikeRecord::getTargetId, postId)
                .eq(LikeRecord::getType, type));
        return c == null ? 0L : c;
    }
    // ==================================================================================
    //  3.7.3 标记单条已读
    // ==================================================================================

    @Override
    public void markRead(Long notificationId, Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        Notification n = notificationMapper.selectById(notificationId);
        if (n == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        // ⭐⭐ 归属校验（横向越权防护，T-ANON-022）
        //    ⚠️ 这里必须**先判存在、再判归属**：顺序反了会把"通知不存在"误报成"无权限"，
        //       用户看到「你没有权限」会以为是自己账号的问题。
        if (!userId.equals(n.getUserId())) {
            log.warn("⭐ 试图标记他人通知为已读：notificationId={}, 操作人={}, 实际归属={}",
                    notificationId, userId, n.getUserId());
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作该通知");
        }

        // ⭐ 幂等：已读的再标一次仍成功（不报错、也不刷新 read_at）
        if (Boolean.TRUE.equals(n.getIsRead())) {
            return;
        }
        notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getId, notificationId)
                .eq(Notification::getIsRead, false)   // ⭐ 只有未读才写，避免覆盖首次已读时间
                .set(Notification::getIsRead, true)
                .set(Notification::getReadAt, java.time.LocalDateTime.now()));
    }

    // ==================================================================================
    //  3.7.4 全部标记已读
    // ==================================================================================

    /**
     * 全部标记已读。
     *
     * <p><b>⭐⭐ 一条 UPDATE 完成</b>（文档明确要求）：一次 SQL 处理所有未读，
     * <b>不循环单条</b>。一个攒了 200 条未读的用户点一次"全部已读"，
     * 循环写法就是 200 次数据库往返 —— 而它明明可以是一次。
     *
     * <p><b>⭐ 只用 {@code user_id + is_read=0} 两个条件</b>：
     * 不带时间范围（用户就是要"全清"），也不带类型 ——
     * 审核类通知虽然不能"关闭"，但**已读是另一件事**（用户可以知道它存在但不想看角标）。
     */
    @Override
    public int markAllRead(Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        int updated = notificationMapper.update(null, new LambdaUpdateWrapper<Notification>()
                .eq(Notification::getUserId, userId)
                .eq(Notification::getIsRead, false)
                .set(Notification::getIsRead, true)
                .set(Notification::getReadAt, java.time.LocalDateTime.now()));
        log.debug("全部标记已读：userId={}, 影响 {} 条", userId, updated);
        return updated;
    }
}