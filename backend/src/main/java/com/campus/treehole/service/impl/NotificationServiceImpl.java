package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.NotificationResponse;
import com.campus.treehole.entity.Notification;
import com.campus.treehole.enums.NotificationType;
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
}
