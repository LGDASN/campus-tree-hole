package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.security.JwtUtil;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.security.annotation.RequireAuditor;
import com.campus.treehole.security.annotation.RequireLogin;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 鉴权验证接口 —— 用于验证 JWT 与三级鉴权注解的链路是否打通。
 *
 * <p><b>为什么需要这个接口</b>：{@code /health} 在拦截器的排除清单里，
 * 走不到鉴权逻辑，因此**无法用来验证 JWT 与注解是否生效**。
 * 本接口刻意不排除，四个端点分别覆盖四种鉴权情形，
 * 是阶段一"三级鉴权注解"这项任务的<b>可验证凭据</b>。
 *
 * <p><b>验证方法</b>（把 token 换成真实登录返回的）：
 * <pre>
 * # ① 无 token 访问受保护接口 → 应返回 10002
 * curl http://localhost:8080/api/v1/probe/need-login
 *
 * # ② 带 token 访问 → 应返回 code=0，且 data 里能看到当前身份
 * curl -H "Authorization: Bearer &lt;token&gt;" http://localhost:8080/api/v1/probe/need-login
 *
 * # ③ 用普通用户 token 访问审核员接口 → 应返回 10003
 * # ④ 用审核员 token 访问管理员接口 → 应返回 10003
 * </pre>
 *
 * <p><b>是否保留</b>：建议保留 —— 它能证明鉴权有效，答辩时可现场演示；
 * 且不暴露任何业务数据。若不想留，删除本文件即可，不影响其他功能。
 */
@Slf4j
@Tag(name = "00. 鉴权验证", description = "验证 JWT 与三级鉴权注解（仅供开发与答辩演示，不含业务数据）")
@RestController
@RequestMapping("/probe")
@RequiredArgsConstructor
public class AuthProbeController {

    private final JwtUtil jwtUtil;

    @Operation(summary = "公开端点", description = "不标任何注解，任何人都能访问。应返回 code=0")
    @GetMapping("/public")
    public Result<Map<String, Object>> publicEndpoint() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "公开接口，无需登录");
        data.put("isLogin", UserContext.isLogin());
        data.put("userId", UserContext.getUserIdOrNull());   // 未登录为 null
        return Result.success(data);
    }

    @Operation(summary = "登录端点（@RequireLogin）",
            description = "未登录应返回 10002；已登录返回 code=0 并显示当前身份")
    @RequireLogin
    @GetMapping("/need-login")
    public Result<Map<String, Object>> needLogin() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "已通过登录校验");
        data.put("userId", UserContext.requireUserId());
        data.put("role", UserContext.require().getRole());
        data.put("school", UserContext.requireSchool());
        return Result.success(data);
    }

    @Operation(summary = "审核员端点（@RequireAuditor）",
            description = "role 非 auditor/admin 应返回 10003")
    @RequireAuditor
    @GetMapping("/need-auditor")
    public Result<Map<String, Object>> needAuditor() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "已通过审核员校验");
        data.put("userId", UserContext.requireUserId());
        data.put("role", UserContext.require().getRole());
        return Result.success(data);
    }

    @Operation(summary = "管理员端点（@RequireAdmin）",
            description = "role 非 admin 应返回 10003（⭐auditor 也会被拒，验证权限不越级）")
    @RequireAdmin
    @GetMapping("/need-admin")
    public Result<Map<String, Object>> needAdmin() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "已通过管理员校验");
        data.put("userId", UserContext.requireUserId());
        data.put("role", UserContext.require().getRole());
        return Result.success(data);
    }

    @Operation(summary = "退出登录（作废当前 token）",
            description = "把当前 token 加入 Redis 黑名单，之后再用同一 token 应返回 10002")
    @RequireLogin
    @DeleteMapping("/logout")
    public Result<Void> logout(@RequestHeader("Authorization") String authorization) {
        // 阶段二会把这个逻辑搬进 AuthController.logout（见《接口文档.md》3.1.3）。
        // 这里先接上，是为了让"JWT 可作废"这一机制在阶段一就能验证 ——
        // 否则会留下"退出登录无效、token 7 天内一直可用"的隐患。
        jwtUtil.invalidate(JwtUtil.stripPrefix(authorization));
        return Result.success();
    }
}
