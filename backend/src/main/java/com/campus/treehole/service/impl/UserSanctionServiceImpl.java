package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.UserSanctionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 账号处罚服务实现 —— 唯一改动 {@code user.status} / {@code ban_until} 的地方。
 *
 * <p><b>⭐⭐ 本类是「把敏感能力关进一个房间」的实践</b>：
 * 审核模块需要"封禁用户"，但它同时被禁止触碰 user 表。
 * 解法不是给它开白名单，而是<b>把"改账号状态"这件事单独关起来</b> ——
 * 审核服务只传 {@code userId + 天数 + 原因}，它自己仍然看不到任何账号数据。
 *
 * <p>这样 {@code AuditServiceImpl} 里<b>一个 {@code UserMapper} 都没有</b>，
 * 架构断言可以继续严格成立，而功能一点没少。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserSanctionServiceImpl implements UserSanctionService {

    private final UserMapper userMapper;

    /** 禁言天数上限（与《接口文档.md》3.8.3 的约束一致） */
    private static final int MAX_BAN_DAYS = 365;

    @Override
    public LocalDateTime mute(Long userId, int days, String reason) {
        if (userId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "处罚对象不能为空");
        }
        if (days < 1 || days > MAX_BAN_DAYS) {
            throw new BizException(ErrorCode.PARAM_ERROR, "禁言天数只能是 1~" + MAX_BAN_DAYS);
        }
        LocalDateTime until = LocalDateTime.now().plusDays(days);
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "muted")
                .set(User::getBanUntil, until)
                .set(User::getBanReason, reason));
        log.info("禁言生效：userId={}, days={}, until={}", userId, days, until);
        return until;
    }

    @Override
    public void banPermanently(Long userId, String reason) {
        if (userId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "处罚对象不能为空");
        }
        // ⚠️ ban_until 必须**显式写成 NULL**：updateById 会跳过 null 字段，
        //    于是"永久封禁"仍留着旧的解禁时间 —— 用户会以为过几天就能说话。
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "banned")
                .set(User::getBanUntil, null)
                .set(User::getBanReason, reason));
        log.info("永久封禁生效：userId={}", userId);
    }

    @Override
    public void limit(Long userId) {
        if (userId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "处罚对象不能为空");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "limited"));
        log.info("限流生效：userId={}", userId);
    }
}
