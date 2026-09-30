package com.campus.treehole.service;

import com.campus.treehole.dto.request.ChangePasswordRequest;
import com.campus.treehole.dto.response.UserInfoResponse;

/**
 * 用户个人中心服务（《接口文档.md》3.1 的 {@code /user/*} 部分）。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）</b>：Controller 只做参数接收与返回，
 * 业务规则全在本层；本层抛 {@code BizException}，Controller 不写 try-catch。
 *
 * <p><b>当前实现范围</b>：当前用户信息 3.1.4、修改密码 3.1.5。
 * 我的树洞 / 我的评论 / 我的收藏 / 隐私设置将在后续任务中补充。
 */
public interface UserService {

    /**
     * 当前用户信息 —— 对应 {@code GET /user/me}（3.1.4）。
     *
     * <p><b>用户身份从 {@code UserContext} 取，不由 Controller 传参</b>：
     * 这样"只能查自己"成为实现的固有性质，而不是依赖调用方自觉 ——
     * 接口天然不存在"查别人"的可能。
     *
     * @return 基本资料（含脱敏手机号）+ 三类内容计数
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10002} 未登录 · {@code 10004} token 有效但用户已被删除（账号注销等边界情形）
     */
    UserInfoResponse getCurrentUser();

    /**
     * 修改密码 —— 对应 {@code PUT /user/password}（3.1.5）。
     *
     * <p><b>⭐ 必须验证原密码</b>：这是本接口的安全核心。若不验原密码，
     * 任何拿到有效 token 的人（例如借用未锁屏手机、或 token 被 XSS 窃取）
     * 都能直接改密码并<strong>永久占据账号</strong> —— 而验证原密码后，
     * 攻击者至少还需要知道当前密码。
     *
     * <p><b>⚠️ 改密后不强制下线（本项目明确取舍，非遗漏）</b>：
     * JWT 无状态，强制下线需要维护"用户级 token 版本号"并在每次鉴权时比对，
     * 属于为一把钥匙换掉整栋楼的锁。取舍理由见《接口文档.md》3.1.5 的设计思路。
     *
     * @param request 原密码 + 新密码
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10005} 原密码错误 · {@code 10001} 新密码与原密码相同 ·
     *         {@code 10002} 未登录 · {@code 10004} 用户已不存在
     */
    void changePassword(ChangePasswordRequest request);
}
