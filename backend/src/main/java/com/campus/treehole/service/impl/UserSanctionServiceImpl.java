package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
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
        assertNotAdministrator(userId, "禁言");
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
        assertNotAdministrator(userId, "永久封禁");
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
        assertNotAdministrator(userId, "限流");
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "limited"));
        log.info("限流生效：userId={}", userId);
    }

    /**
     * ⭐ 保护性约束：**不能处置管理员账号**（《接口文档.md》3.8.3 / 3.11.2 / 4.4）。
     *
     * <p><b>为什么这道闸必须装在这里，而不是装在 {@code AuditServiceImpl}</b>：
     * 审核模块被硬约束禁止触碰 {@code user} 表（「拿不到 user 表就写不出泄露 userId 的代码」），
     * 因此它<b>没有能力</b>判断"这个作者是不是管理员"。角色判断只能发生在
     * 「唯一有权限改 user 表」的这个房间里。否则审核路径就是绕过保护的后门：
     * 管理员发过内容 → 被举报 → 审核员处置时选 {@code ban} → 管理员被永久封禁，无法恢复。
     *
     * <p><b>为什么只管 {@code mute/banPermanently/limit}、不管 {@link #applyStatus}</b>：
     * 那三个入口的调用方是审核路径（它没有策略层）；而 {@code applyStatus} 的调用方是
     * 管理端，已经在 {@code AdminServiceImpl#updateUserStatus} 里做了同一道校验。
     * 两处各守一侧、互不重复，也不用担心将来多一条写入路径 —— 因为改 user 表只有这里能改。
     *
     * <p><b>为什么不用 {@code selectById}</b>：那会把 {@code password_hash} 读进内存。
     * 这里只取 {@code role} 一列，与"审核端只 select 必要列"是同一个原则。
     *
     * @param userId 目标用户；查不到时<b>不在这里报错</b>（保持原行为：后续 UPDATE 影响 0 行）
     * @param action 动作名，仅用于日志
     */
    private void assertNotAdministrator(Long userId, String action) {
        // ⚠️ 这里用 QueryWrapper + 显式列名，而不是 LambdaQueryWrapper：
        //    ① 只取 role 一列的需求用字符串列名更直观；
        //    ② LambdaQueryWrapper 依赖 MyBatis-Plus 的 lambda 缓存（由 Spring 上下文初始化），
        //       在没有容器的单元测试里会抛 "can not find lambda cache for this entity" ——
        //       这条保护逻辑必须有测试兜着，不能因为"测不了"而放弃覆盖。
        User target = userMapper.selectOne(new QueryWrapper<User>()
                .select("id", "role")
                .eq("id", userId));
        if (target == null) {
            return;
        }
        if ("admin".equals(target.getRole())) {
            log.warn("⭐ 拦截一次针对管理员账号的处罚：action={}, targetId={}", action, userId);
            throw new BizException(ErrorCode.FORBIDDEN,
                    "不能处置管理员账号 —— 这是防止误操作把自己或同伴封禁的最后一道闸");
        }
    }

    /**
     * 任意状态设置（管理端 3.11.2）。
     *
     * <p><b>⭐⭐ 必须用 UpdateWrapper 显式 set</b>：{@code normal} 与"永久封禁"都要把
     * {@code ban_until} 写成 {@code NULL}，而 {@code updateById} 默认会<b>跳过 null 字段</b>
     * （{@code FieldStrategy.NOT_NULL}）—— 那会让"解禁"变成"什么都没改"，
     * 用户明明该恢复却仍然发不了帖，<b>而且不报错</b>。
     * 这个坑在阶段四任务 8 已经踩过一次。
     */
    @Override
    public void applyStatus(Long userId, String status, LocalDateTime banUntil, String reason) {
        if (userId == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "目标用户不能为空");
        }
        LambdaUpdateWrapper<User> wrapper = new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, status)
                // ⭐ 显式写 null：normal / 永久封禁都必须真正落成 NULL
                .set(User::getBanUntil, banUntil);
        // ⭐ reason 为 null 表示"不改动已有 ban_reason"（normal 时保留处罚历史）
        if (reason != null) {
            wrapper.set(User::getBanReason, reason);
        }
        userMapper.update(null, wrapper);
        log.info("账号状态已更新：userId={}, status={}, banUntil={}", userId, status, banUntil);
    }
}