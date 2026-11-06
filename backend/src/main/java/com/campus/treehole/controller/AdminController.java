package com.campus.treehole.controller;

import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.UserListItemResponse;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端接口（《接口文档.md》3.11）。
 *
 * <p><b>当前实现范围</b>：用户列表（3.11.1）。
 * 禁言/封禁（3.11.2）、操作日志（3.11.3）、参数配置（3.11.4/3.11.5）后续补充。
 *
 * <p><b>⭐⭐⭐ 类级 {@code @RequireAdmin}</b>：管理端只对管理员开放 ——
 * 审核员不参与账号管理（他们的职责是判断内容，不是处置人）。
 */
@Slf4j
@Tag(name = "11. 管理端", description = "用户管理 / 操作日志 / 参数配置")
@RestController
@RequiredArgsConstructor
@RequireAdmin
public class AdminController {

    private final AdminService adminService;

    /**
     * 用户列表 —— {@code GET /admin/users}（3.11.1）。
     */
    @Operation(summary = "用户列表",
            description = """
                    分页查询用户列表，支持按手机号、学校、状态、角色筛选。

                    **⭐⭐⭐ 手机号在管理端也必须脱敏**（`138****0000`）：
                    很多人会认为「管理员当然能看完整手机号」，本项目**刻意不这样做**：
                    ① 管理员是**学生团队成员**，不是平台正式员工，
                    **没有理由知道其他同学的完整手机号**；
                    ② 若将来排查问题确需完整号码，应走**单独的、有审计的流程**
                    （本项目未实现，但设计上留了这条边界）；
                    ③ 需要定位用户时用 `userId` 即可 ——
                    **手机号对中国用户是强身份标识，能不给就不给**。

                    **⭐⭐⭐ `phone` 查询必须精确匹配**：模糊匹配（`LIKE '138%'`）
                    等于提供了一个「号段枚举」接口，可被用来**批量试探哪些号码注册过**。
                    因此本接口：① 用 `eq` 而非 `like`；② **入参必须是完整 11 位手机号**，
                    传 3 位会直接报 `10001`。

                    **⭐ 本接口不返回 `password_hash`**（连"无意义的哈希"也不返回）：
                    出参用专用 VO 而不是 `User` 实体 ——
                    **直接返回实体是最容易泄露敏感字段的写法**
                    （实体加字段，接口就会自动多返回一个，而没人会去检查）。

                    **⭐ `violationCount`**：与审核端一致，**给聚合统计而不给内容细节** ——
                    管理员判断"是否累犯"只需要这个数字。

                    **错误码**：`10001`（`status`/`role` 非法、手机号格式非法、
                    `page` < 1、`size` 超 100）· `10003`（非管理员）。
                    """)
    @GetMapping("/admin/users")
    public Result<PageResult<UserListItemResponse>> listUsers(
            @RequestParam(required = false) String phone,
            @RequestParam(required = false) String school,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.success(adminService.listUsers(phone, school, status, role, page, size));
    }
}
