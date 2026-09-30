package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;
import com.campus.treehole.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

                    **注意**：请求体中的 `password` 字段为项目实现时对原接口文档的补充 ——
                    原文档只列了 phone/code/school/agreed，但登录接口要求密码，
                    故注册时必须一并设置（详见《接口文档.md》3.1.1 的设计思路）。

                    **`agreed` 必须显式传 `true`**（BR-004：公约不得默认勾选）。

                    **`code`（短信验证码）当前版本暂不校验**，字段保留以备后续接入。
                    """)
    @PostMapping("/register")
    public Result<LoginResponse> register(@Valid @RequestBody RegisterRequest request) {
        return Result.success(authService.register(request));
    }
}
