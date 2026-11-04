package com.campus.treehole.service;

import java.time.LocalDateTime;

/**
 * 账号处罚服务 —— **唯一有权限改动 {@code user.status} / {@code ban_until} 的地方**。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么要单独拆出这个服务（而不是在审核服务里直接改 user 表）</h2>
 *
 * <p>审核模块有一条硬约束：<b>禁止触碰 {@code user} 表</b>
 * （《开发流程文档.md》阶段四任务 12，由
 * {@code NoIdentityLeakTest.auditModuleNeverTouchesUserTable} 自动断言）。
 * 理由是「<b>拿不到 user 表，就写不出泄露 userId 的代码</b>」——
 * 那是匿名产品最硬的一道防线。
 *
 * <p>但「封禁用户」这个动作本身<b>必须</b>改 user 表。两者不冲突：
 * <b>把"改账号状态"这件事关进一个专门的、职责单一的服务里</b>，
 * 审核服务只传"处罚谁 + 多久 + 为什么"，<b>它自己仍然看不到任何账号数据</b>。
 *
 * <p>这比"给审核服务开个白名单"好得多：白名单一旦开了，
 * 将来往审核服务里塞任何 user 查询都不会再被测试拦住。
 *
 * <h2>⚠️ 本服务只做"改状态"，不做"查身份"</h2>
 *
 * <p>入参是 {@code userId}，由调用方通过受控反查入口
 * （{@code AuthService.ownerIdOfPost} / {@code ownerIdOfComment}）取得。
 * 本服务<b>不提供任何"根据内容反查作者"的能力</b> —— 那会让反查出口又多一个。
 */
public interface UserSanctionService {

    /**
     * 禁言（可浏览、不可发帖/评论）。
     *
     * @param userId   被处罚用户
     * @param days     天数（1~365）
     * @param reason   处罚原因（会展示给用户，必须可读）
     * @return 实际生效的解禁时间
     */
    LocalDateTime mute(Long userId, int days, String reason);

    /**
     * 永久封禁（仅可登录查看原因）。
     *
     * <p><b>⚠️ 必须把 {@code ban_until} 显式写成 {@code NULL}</b>：
     * 若沿用旧值，用户会以为"过几天就能说话"，实际却是永久 ——
     * 而 MyBatis-Plus 的 {@code updateById} 默认会<b>跳过 null 字段</b>，
     * 所以这里用 UpdateWrapper 显式 set。
     *
     * @param userId 被处罚用户
     * @param reason 处罚原因
     */
    void banPermanently(Long userId, String reason);

    /**
     * 限流（内容仍可见，但该用户被视为受限账号）。
     *
     * @param userId 被限流用户
     */
    void limit(Long userId);
}
