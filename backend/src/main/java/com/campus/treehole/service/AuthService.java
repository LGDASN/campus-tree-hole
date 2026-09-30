package com.campus.treehole.service;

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
}
