package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.LoginRequest;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证与账号接口（《接口文档.md》3.1）。
 *
 * <p><b>⭐ 本类刻意标记为"薄"</b>：每个方法只做三件事 ——
 * 接参数、调 Service、包 {@code Result}。
 * <b>不许在这里写任何业务判断</b>（比如自己校验手机号是否已存在），
 * 也不写 try-catch（异常统一由 {@code GlobalExceptionHandler} 处理）。
 * 这样接口文档与实际行为才对得上，查问题时也只需看 Service 一处。
 *
 * <p><b>当前实现范围</b>：注册 3.1.1（公开接口，无需鉴权）。
 */
@Slf4j
@Tag(name = "01. 认证与账号", description = "注册 / 登录 / 退出 / 资料 / 隐私设置")
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /**
     * 注册 —— {@code POST /auth/register}（3.1.1）。
     *
     * <p><b>公开接口</b>：不标 {@code @RequireLogin}，未登录即可访问。
     *
     * <p><b>⭐ 为什么 {@code @Valid} 必须加</b>：它触发 {@code RegisterRequest} 上的
     * 注解校验（手机号格式、密码强度等）。漏了它，这些注解形同虚设 ——
     * 前端一绕过，脏数据就进库了。<b>前端校验只是体验，服务端校验才是防线。</b>
     */
    @Operation(summary = "注册",
            description = """
                    手机号 + 密码 + 学校注册，注册即登录（直接返回 token）。

                    **注意**：请求体的 `password` 字段是对原接口文档的补充（原文档只列了
                    phone/code/school/agreed），并已**移除短信验证码 `code`** ——
                    短信服务商需企业主体才能申请，本项目为学生个人身份，该链路不可用。

                    **`agreed` 必须显式传 `true`**（BR-004：公约不得默认勾选）。
                    """)
    @PostMapping("/register")
    public Result<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        return Result.success(authService.register(request));
    }

    /**
     * 登录 —— {@code POST /auth/login}（3.1.2）。
     *
     * <p><b>公开接口</b>：不标 {@code @RequireLogin}。
     *
     * <p><b>⭐ 三个错误码都在 Service 层判定，Controller 不做任何分支</b>：
     * 这样"防账号枚举"的逻辑集中在 {@code AuthServiceImpl.login} 一处，
     * 不会因为 Controller 里多写一个 if 而漏掉某条路径。
     */
    @Operation(summary = "登录",
            description = """
                    手机号 + 密码登录，签发 JWT（7 天有效）。

                    **⭐ 防账号枚举**：`10005` 同时覆盖"手机号不存在"与"密码错误"两种情况，
                    返回的码与文案完全一致，攻击者无法据此判断某个手机号是否注册过。

                    **错误码**：
                    - `10005` 手机号不存在 / 密码错误（**统一返回，不区分**）
                    - `10006` 密码正确但账号已被封禁（**校验放在密码之后**，不提前暴露账号状态）
                    - `10008` 连续失败 5 次，账号锁定 10 分钟（FR-ACC-008）
                    """)
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.success(authService.login(request));
    }

    /**
     * 退出登录 —— {@code POST /auth/logout}（3.1.3）。
     *
     * <p><b>需要登录</b>（{@code @RequireLogin}）：未携带 token 或 token 已失效返回 {@code 10002}。
     * 注意 <b>JWT 无状态，退出只能靠服务端黑名单</b>——详见 {@code AuthService.logout} 的说明。
     *
     * <p><b>⭐ 为什么直接读原始请求头而不是从 UserContext 取</b>：
     * 黑名单要记的是"<b>这一个 token</b>"，而 {@code UserContext} 只保留了 userId/role/school，
     * 不含 token 本身（那是刻意的——登录态上下文里不该放凭证）。
     * 因此这里必须把原始 `Authorization` 头透传给 Service。
     */
    @Operation(summary = "退出登录",
            description = """
                    把当前 token 加入服务端黑名单（TTL = token 剩余有效期），使其立即失效。

                    **为什么 JWT 需要服务端退出**：JWT 无状态、签发后无法撤销。
                    若只清前端 localStorage，被复制走的 token 在剩余 7 天内仍可用。

                    **前端拿到 `code=0` 后需清除本地 token 与用户信息**（两者都要做）。

                    **幂等**：重复调用不会报错。

                    **Redis 不可用时降级**：等于"仅前端清除"，接口仍返回成功（不会因缓存故障而无法退出）。
                    """)
    @RequireLogin
    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        authService.logout(authorization);
        return Result.success();
    }
}
