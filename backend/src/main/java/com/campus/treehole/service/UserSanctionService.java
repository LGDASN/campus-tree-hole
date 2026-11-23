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
 *
 * <h2>⭐ 管理员账号受保护（3.8.3 / 3.11.2 / 4.4）</h2>
 *
 * <p>{@link #mute} / {@link #banPermanently} / {@link #limit} 在动库之前会查一次目标
 * 的 {@code role}，<b>目标是 {@code admin} 时抛 {@code 10003}</b>，且不写任何状态。
 *
 * <p><b>为什么这道闸只能装在这里</b>：审核模块被硬约束禁止触碰 {@code user} 表
 * （拿不到 user 表就写不出泄露 userId 的代码），它<b>没有能力</b>判断"作者是不是管理员"。
 * 若不做这一步，"管理员发过内容 → 被举报 → 审核员处置时选 {@code ban}"就能把管理员
 * 永久封禁、无法恢复 —— 正好绕开管理端的同一道保护。
 *
 * <p>{@link #applyStatus} <b>刻意不做</b>该校验：它的调用方（管理端）已经做了，
 * 保持"能写什么"与"该不该写"的分工不变。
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
    /**
     * 按管理端的**任意状态**设置账号状态（3.11.2）—— 唯一的"万能"入口。
     *
     * <p><b>⭐ 为什么管理端要复用本接口而不是自己改 {@code user} 表</b>：
     * 项目硬约束第 6 条：「任何需要改 {@code user.status} / {@code ban_until} /
     * {@code ban_reason} 的地方，只调 {@code UserSanctionService}」。
     * 若这里另开一条写入路径，就出现了"两个地方能改账号状态"，
     * 而将来要加"处置时必须同时写审计/发通知"这类横切逻辑时，<b>必然会漏掉其中一处</b>。
     *
     * <p><b>⚠️ 本方法不做策略校验</b>（例如"不能处置管理员"）：
     * 那是调用方（管理端）的业务规则。本方法只负责<b>把状态写对</b>。
     * <b>把"能写什么"与"该不该写"分开，两者的变更理由完全不同。</b>
     *
     * @param userId   目标用户
     * @param status   {@code normal} / {@code muted} / {@code limited} / {@code banned}
     * @param banUntil 解禁时间；{@code null} 表示永久或不适用
     *                 （{@code normal} / {@code limited} 传 {@code null}）
     * @param reason   处置原因（会展示给用户）；{@code null} 表示**不改动**已有的 ban_reason
     *                 （{@code normal} 时用它保留处罚历史）
     */
    void applyStatus(Long userId, String status, LocalDateTime banUntil, String reason);
}