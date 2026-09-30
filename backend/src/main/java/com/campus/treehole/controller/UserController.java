package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.UserInfoResponse;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户个人中心接口（《接口文档.md》3.1 的 {@code /user/*} 部分）。
 *
 * <p><b>⭐ 类级标 {@code @RequireLogin}</b>：本 Controller 下全部接口都要求登录，
 * 标在类上比逐个方法标更不容易漏（新增方法时自动继承登录要求）。
 * 个别方法若需要更高权限，可在方法上叠加更严格的注解（方法级优先，见 {@code AuthInterceptor}）。
 *
 * <p><b>当前实现范围</b>：当前用户信息 3.1.4。
 */
@Slf4j
@Tag(name = "02. 个人中心", description = "当前用户信息 / 改密 / 我的树洞·评论·收藏 / 隐私设置")
@RestController
@RequestMapping("/user")
@RequireLogin
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * 当前用户信息 —— {@code GET /user/me}（3.1.4）。
     *
     * <p><b>无请求参数</b>：用户身份从 token 解析后写入的 {@code UserContext} 取，
     * 不从 URL 或 Query 传 userId —— 这样接口天然不存在"查别人"的可能。
     */
    @Operation(summary = "当前用户信息",
            description = """
                    获取当前登录用户的基本信息与三类内容计数，用于个人中心与顶栏展示。

                    **⭐ 手机号已脱敏**（如 `138****1234`）—— 即使是本人的信息也脱敏，
                    脱敏口径统一在服务端，前端直接展示即可、不做二次处理。

                    **计数口径**：
                    - `postCount` 经 `anonymous_identity` 中转，只统计已绑定帖子的身份
                    - `commentCount` 同样经身份表中转（含二级回复）
                    - `favoriteCount` 按**真实用户**统计（与收藏去重键一致）
                    """)
    @GetMapping("/me")
    public Result<UserInfoResponse> me() {
        return Result.success(userService.getCurrentUser());
    }
}
