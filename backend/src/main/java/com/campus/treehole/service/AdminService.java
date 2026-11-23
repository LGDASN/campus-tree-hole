package com.campus.treehole.service;

import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.dto.response.UserListItemResponse;

/**
 * 管理端服务（《接口文档.md》3.11）。
 *
 * <p><b>当前实现范围</b>：用户列表（3.11.1）。
 * 禁言/封禁（3.11.2）、操作日志（3.11.3）、参数配置（3.11.4/3.11.5）后续补充。
 *
 * <hr>
 *
 * <h2>⭐⭐ 管理端的两条"反直觉"约束（都在本服务里）</h2>
 *
 * <ol>
 *   <li><b>手机号在管理端也脱敏</b>：管理员是学生团队成员，不是平台正式员工，
 *       <b>没有理由知道其他同学的完整手机号</b>。</li>
 *   <li><b>手机号查询必须精确匹配</b>：模糊匹配（{@code LIKE '138%'}）
 *       等于提供了一个"号段枚举"接口，可被用来<b>批量试探哪些号码注册过</b>。</li>
 * </ol>
 */
public interface AdminService {

    /**
     * 用户列表 —— {@code GET /admin/users}（3.11.1）。
     *
     * @param phone  手机号（<b>精确匹配</b>；为 null 表示不按手机号筛选）
     * @param school 学校
     * @param status 账号状态
     * @param role   角色
     * @param page   页码（从 1 起，默认 1）
     * @param size   每页条数（默认 20、最大 100）
     * @return 普通分页结果（管理端需要"共 N 条"，所以不用游标）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 参数非法（含手机号格式非法）
     */
    PageResult<UserListItemResponse> listUsers(String phone, String school, String status,
                                               String role, Integer page, Integer size);
    /**
     * 修改用户账号状态 —— {@code PUT /admin/users/{id}/status}（3.11.2）。
     *
     * <p><b>⭐⭐⭐ 禁止处置管理员账号</b>：看似多余，但这是防止权限滥用/误操作的
     * <b>最后一道闸</b> —— 如果只有一个管理员账号，误操作会让<b>自己把自己封了（无法恢复）</b>。
     *
     * <p><b>⭐⭐ {@code reason} 必填且同步告知用户</b>（BR-033）。
     *
     * <p><b>⭐⭐ 到期自动解除由定时任务负责</b>：{@code ban_until} 记录到期时间，
     * 每分钟扫描并恢复为 {@code normal}。**不在登录时判断是否过期** ——
     * 那样长期不登录的用户状态会一直挂着，管理端列表看不到真实状态。
     *
     * @param operatorId 操作人（用于「不能处置管理员」与「不能处置自己」的判断，可空）
     * @param userId     目标用户
     * @param request    目标状态 + 天数 + 原因
     * @return 变更后的状态与解禁时间
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 用户不存在 · {@code 10003} 目标是管理员 ·
     *         {@code 10001} 状态非法 / 缺 {@code banDays} / 越界 / 原因为空
     */
    com.campus.treehole.dto.response.AdminUserStatusResponse updateUserStatus(
            Long operatorId, Long userId,
            com.campus.treehole.dto.request.AdminUserStatusRequest request);
    /**
     * 查询系统参数 —— {@code GET /admin/params}（3.11.4）。
     *
     * <p><b>⚠️ {@code aiAuditThreshold} 读的是 {@code AiProperties}</b>，
     * 与 {@code GET /ai/config} 同源（文档要求"不要做成两个独立的存储"）。
     *
     * @return 全站参数总览
     */
    com.campus.treehole.dto.response.ParamConfigResponse getParams();

    /**
     * 修改系统参数 —— {@code PUT /admin/params}（3.11.5）。
     *
     * <p><b>⭐⭐ 必须校验 {@code defaultTtl ∈ ttlOptions}</b>：
     * 否则前端下拉框选不中默认值，用户会看到一个"没有选中项"的 TTL 选择器 ——
     * <b>这类"配置之间的引用一致性"是最容易漏的校验</b>。
     *
     * <p><b>⭐⭐ 限流值必须有上下界</b>：误填 {@code 0} 等于<b>禁言全站</b>，
     * 误填 {@code 999999} 等于没有限制。
     *
     * @param request 变更项（全部可选）
     * @return 变更前后两份参数（供审计快照）
     */
    com.campus.treehole.dto.response.ParamConfigUpdateResponse updateParams(
            com.campus.treehole.dto.request.ParamConfigRequest request);

    /**
     * 恢复默认系统参数 —— {@code POST /admin/params/reset}。
     *
     * <p>默认值来自启动快照（yml），TTL 档位 / 默认 TTL / 各项限流一次性回到初始值；
     * AI 审核阈值也恢复为启动值（它与 AI 配置同源）。
     *
     * <p><b>⭐ 必须记 {@code EDIT_PARAM} 前后快照</b>：恢复默认同样是影响全站的操作。
     */
    com.campus.treehole.dto.response.ParamConfigUpdateResponse resetParams();
}