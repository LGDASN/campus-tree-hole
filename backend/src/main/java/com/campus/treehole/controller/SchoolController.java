package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.SchoolCreateRequest;
import com.campus.treehole.dto.request.SchoolDeleteRequest;
import com.campus.treehole.dto.request.SchoolStatusRequest;
import com.campus.treehole.dto.request.SchoolUpdateRequest;
import com.campus.treehole.dto.response.AdminSchoolResponse;
import com.campus.treehole.dto.response.SchoolCreateResponse;
import com.campus.treehole.dto.response.SchoolResponse;
import com.campus.treehole.dto.response.SchoolUpdateResponse;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.service.SchoolService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学校管理接口（《接口文档.md》3.12）。
 *
 * <p><b>⚠️ 本类刻意不标类级 {@code @RequireAdmin} / {@code @RequireLogin}</b>：
 * {@code GET /schools} 必须能被<b>匿名</b>访问（注册页在拿 token 之前就要渲染学校下拉框），
 * 而管理端接口要标 {@code @RequireAdmin}。
 * 两者权限要求不同，因此<b>逐个方法标注解</b>，不设类级默认 ——
 * 否则要么公开接口被误拦，要么管理端接口忘了加保护。
 */
@Slf4j
@Tag(name = "12. 学校管理", description = "学校列表（公开）/ 管理端增改启停")
@RestController
@RequiredArgsConstructor
public class SchoolController {

    private final SchoolService schoolService;

    // ==================================================================================
    //  公开接口
    // ==================================================================================

    /**
     * 查询已启用学校列表 —— {@code GET /schools}（3.12.1）。<b>公开接口</b>。
     *
     * <p><b>⭐ 为什么必须是公开的</b>：注册发生在"还没有 token"的阶段。
     * 若本接口要求登录，注册页就无法渲染学校下拉框 ——
     * 而学校是注册的必填项（内容围墙，FR-ACC-003），
     * 这会导致<b>新用户完全无法注册</b>。
     *
     * <p><b>无需在 {@code WebConfig} 的排除清单里加例外</b>：
     * 本方法没有标三级鉴权注解，{@code AuthInterceptor} 会自动放行。
     */
    @Operation(summary = "查询已启用学校列表（公开）",
            description = """
                    返回注册页下拉框所需的学校列表。**未登录可访问**。

                    **⭐ 为什么必须公开**：注册发生在"还没有 token"的阶段。
                    若要求登录，注册页无法渲染学校下拉框，而学校是注册必填项 ——
                    那会导致**新用户完全无法注册**。

                    **为什么返回 `[{id, name}]` 而不是字符串数组**：
                    为将来的实体化预留 `id`。前端 `el-select` 用 `value=id` / `label=name`。

                    **只返回启用中的学校**：停用的不出现在注册选项中，
                    但已注册用户不受影响（他们的 `user.school` 不变）。
                    """)
    @GetMapping("/schools")
    public Result<List<SchoolResponse>> listSchools() {
        return Result.success(schoolService.listEnabledSchools());
    }

    // ==================================================================================
    //  管理端接口（@RequireAdmin）
    // ==================================================================================

    /**
     * 查询全部学校（含停用）—— {@code GET /admin/schools}（3.12.2）。
     *
     * <p><b>⭐ 管理端必须能看到停用项</b>：否则停用后它就"消失"了，无法再启用回来。
     * 同时返回 {@code userCount} / {@code postCount} 供<b>停用前的影响评估</b>。
     */
    @Operation(summary = "查询全部学校列表（含停用）",
            description = """
                    管理端学校列表，含停用项与统计信息。

                    **⭐ 必须能看到停用的学校**：否则停用后它就"消失"了，无法再启用回来。

                    **`userCount` / `postCount` 用于停用前的影响评估**：
                    管理员在停用某校前应知道有多少用户与内容受影响。
                    统计用聚合查询一次算出，不是逐校查询。

                    **⚠️ 统计数只作提示，不阻止停用**：校内试运行、学校数极少，
                    不需要"有数据就不许停用"这类复杂约束。
                    """)
    @RequireAdmin
    @GetMapping("/admin/schools")
    public Result<List<AdminSchoolResponse>> listAllSchools() {
        return Result.success(schoolService.listAllSchools());
    }

    /**
     * 新增学校 —— {@code POST /admin/schools}（3.12.3）。
     *
     * <p><b>⭐ 必须记操作日志</b>（{@code EDIT_SCHOOL}，含快照）：
     * 新增学校会<b>扩大可注册范围</b>，属于影响内容围墙边界的操作。
     */
    @Operation(summary = "新增学校",
            description = """
                    向白名单新增一所学校。**新增的学校默认启用**（添加后立即可用）。

                    **`name` 全局唯一**：服务端先 `trim()` 再比对 ——
                    `"演示大学"` 与 `"演示大学 "` 必须是同一所，否则会出现在注册页选了一个、
                    服务端匹配到另一个的情况，且这类问题在测试中极难发现。

                    **`reason` 必填**：本接口必须记入操作日志，而
                    `operation_log.reason` 是 `NOT NULL`（无理由的处置等于无法追责）。
                    新增学校会扩大可注册范围，必须可追溯。

                    **错误码**：`10001` 名称为空/超长/已存在（并发重复添加也返回此码）
                    """)
    @LogOperation(action = "EDIT_SCHOOL", target = "school", reason = "#request.reason")
    @RequireAdmin
    @PostMapping("/admin/schools")
    public Result<SchoolCreateResponse> createSchool(@Valid @RequestBody SchoolCreateRequest request) {
        return Result.success(schoolService.createSchool(request));
    }

    /**
     * 启用 / 停用学校 —— {@code PUT /admin/schools/{id}/status}（3.12.4）。
     *
     * <p><b>⭐⭐ 最重要的防线在 Service 里：不允许停用最后一所启用中的学校。</b>
     * 白名单为空时所有注册都会被拒，而管理员往往要到用户反馈时才发现。
     */
    @Operation(summary = "启用 / 停用学校",
            description = """
                    启用或停用一所学校。**停用后该校不再出现在注册选项与公开列表中**，
                    已注册用户不受影响（他们的 `user.school` 不变）。

                    **⭐⭐ `10001` 不允许停用最后一所启用中的学校**：
                    白名单为空时**所有注册请求都会被拒**，而管理员往往要到用户反馈时才发现 ——
                    **这是本项目最容易造成"全站注册瘫痪"的误操作**，比限流阈值填 0 更隐蔽。

                    **停用不删除**：历史 `user.school` / `post.school` 仍指向该校名，
                    删除会造成数据语义断裂。本模块也不提供删除接口 —— 停用即等效，且可恢复。

                    **`reason` 必填**：本接口必须记入操作日志（`operation_log.reason` 为 `NOT NULL`）。

                    **幂等**：把已启用的学校再启用一次不报错（重复点开关是常见操作）。

                    **错误码**：`10004` 学校不存在 · `10001` 不允许停用最后一所
                    """)
    @LogOperation(action = "EDIT_SCHOOL", target = "school", reason = "#request.reason")
    @RequireAdmin
    @PutMapping("/admin/schools/{id}/status")
    public Result<Void> updateSchoolStatus(@PathVariable Long id,
                                          @Valid @RequestBody SchoolStatusRequest request) {
        schoolService.updateStatus(id, request);
        return Result.success();
    }

    /**
     * 修改学校名称 —— {@code PUT /admin/schools/{id}}。
     *
     * <p><b>⭐⭐ 只允许改"没有被用户/帖子引用"的学校</b>：
     * 这两张表存的是学校名称字符串而不是外键，改名会让历史数据指向不存在的名字。
     * 这类数据断裂不会报错，只会在筛选/统计时静默错位，因此必须从入口拦住。
     */
    @Operation(summary = "修改学校名称",
            description = """
                    修改学校白名单中的名称（`name` 全局唯一，`reason` 必填并写入操作日志）。

                    **⭐⭐ 已被引用的学校不允许改名**：`user.school` / `post.school` 存的是**名称字符串**
                    （历史设计），改名会让这些数据指向一个不存在的学校。
                    对已在使用的学校，正确做法是**新增一所并停用旧的**。

                    **幂等**：改成同一个名称不报错、不写库。

                    **错误码**：`10004` 学校不存在 · `10001` 名称重复 / 已被引用
                    """)
    @LogOperation(action = "UPDATE_SCHOOL", target = "school",
            reason = "#request.reason", targetId = "#id")
    @RequireAdmin
    @PutMapping("/admin/schools/{id}")
    public Result<SchoolUpdateResponse> updateSchoolName(
            @PathVariable Long id,
            @Valid @RequestBody SchoolUpdateRequest request) {
        return Result.success(schoolService.updateName(id, request));
    }

    /**
     * 删除学校 —— {@code DELETE /admin/schools/{id}}。
     *
     * <p><b>⭐⭐ 只允许删除"没有任何用户与帖子"的学校</b>，且不能删掉最后一所启用中的学校。
     * 仍在使用的学校请用「停用」—— 停用可恢复，且不影响存量数据。
     */
    @Operation(summary = "删除学校（仅空学校）",
            description = """
                    删除白名单中的一所学校（`reason` 必填并写入操作日志）。

                    **⭐⭐ 只允许删除没有任何用户与帖子的学校**：
                    否则 `user.school` / `post.school` 会指向一个不存在的名称。
                    仍在使用的学校应**停用**（可恢复，且存量数据不受影响）。

                    **⭐⭐ 不允许删除最后一所启用中的学校**：白名单为空会让所有注册被拒。

                    **错误码**：`10004` 学校不存在 · `10001` 仍有数据 / 是最后一所启用学校
                    """)
    @LogOperation(action = "DELETE_SCHOOL", target = "school",
            reason = "#request.reason", targetId = "#id")
    @RequireAdmin
    @DeleteMapping("/admin/schools/{id}")
    public Result<SchoolUpdateResponse> deleteSchool(
            @PathVariable Long id,
            @Valid @RequestBody SchoolDeleteRequest request) {
        return Result.success(schoolService.deleteSchool(id, request));
    }
}
