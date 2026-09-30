package com.campus.treehole.service;

import com.campus.treehole.dto.request.LoginRequest;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;

/**
 * 认证与账号服务（《接口文档.md》3.1）。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）</b>：Controller 只做参数接收与返回，
 * 业务规则全在本层；本层抛 {@code BizException}，Controller 不写 try-catch。
 *
 * <p><b>⭐ 本接口还承担一项全项目唯一的职责（跨模块硬约束第 4 条）</b>：
 * 匿名身份生成 {@code getOrCreateIdentity(postId, userId)} ——
 * 任何需要匿名身份的地方都只能调它，<b>不允许在 Post/Comment Service 里自己随机昵称</b>。
 * 三条硬规则（贴内稳定、跨贴重随机、贴内不撞名）只允许在本接口的实现类里写一处。
 * （该方法将在阶段二「匿名身份」任务中补充。）
 */
public interface AuthService {

    /**
     * 注册 —— 对应 {@code POST /auth/register}（3.1.1）。
     *
     * <p><b>注册即登录</b>：成功直接返回 token，省掉"注册成功请登录"这一步 ——
     * 校园产品首次使用必须足够短，多一步就多一批流失。
     *
     * @param request 注册请求（已通过 {@code @Valid} 格式校验）
     * @return 登录态（token / userId / role / school / status）
     * @throws com.campus.treehole.common.exception.BizException
     *         手机号已注册、学校不在启用列表、未同意公约 → {@code 10001}
     */
    LoginResponse register(RegisterRequest request);

    /**
     * 登录 —— 对应 {@code POST /auth/login}（3.1.2）。
     *
     * <p><b>⭐ 防账号枚举是本方法的核心设计</b>：手机号不存在、密码错误、
     * 以及"因失败次数过多被锁定"，对<b>未注册手机号</b>一律返回同一个码与文案。
     *
     * <p><b>错误码的返回条件（顺序即优先级）</b>：
     * <table border="1">
     *   <caption>登录的三个错误码</caption>
     *   <tr><th>条件</th><th>返回</th><th>为什么</th></tr>
     *   <tr><td>手机号不存在 或 密码错误</td><td>{@code 10005}</td>
     *       <td><b>不区分</b>，否则可枚举出哪些手机号已注册</td></tr>
     *   <tr><td>手机号存在 且 失败次数达阈值</td><td>{@code 10008}</td>
     *       <td>该号确实存在，告知锁定不会泄露新信息</td></tr>
     *   <tr><td>手机号存在 且 密码正确 但已被封禁</td><td>{@code 10006}</td>
     *       <td><b>放在密码校验之后</b>：封禁账号输错密码也只返回 10005，
     *           不提前暴露"此账号被封"</td></tr>
     * </table>
     *
     * @param request 登录请求
     * @return 登录态（token / userId / role / school / status）
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10005} 认证失败 · {@code 10008} 失败过多被锁定 · {@code 10006} 账号已封禁
     */
    LoginResponse login(LoginRequest request);
}
