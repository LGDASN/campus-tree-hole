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
}
