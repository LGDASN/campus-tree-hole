package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.response.SchoolResponse;
import com.campus.treehole.service.SchoolService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学校管理接口（《接口文档.md》3.12）。
 *
 * <p><b>⚠️ 本类刻意不标类级 {@code @RequireLogin} / {@code @RequireAdmin}</b>：
 * {@code GET /schools} 必须能被**匿名**访问（注册页在拿 token 之前就要渲染学校下拉框），
 * 而管理端接口（3.12.2–3.12.4）将来要标 {@code @RequireAdmin}。
 * 两者权限要求不同，因此<b>逐个方法标注解</b>，不设类级默认 ——
 * 否则要么匿名接口被误拦，要么管理端接口忘了加保护。
 *
 * <p><b>当前实现范围</b>：查询已启用学校列表 3.12.1。
 */
@Slf4j
@Tag(name = "12. 学校管理", description = "学校列表（公开）/ 管理端增改启停")
@RestController
@RequiredArgsConstructor
public class SchoolController {

    private final SchoolService schoolService;

    /**
     * 查询已启用学校列表 —— {@code GET /schools}（3.12.1）。<b>公开接口</b>。
     *
     * <p><b>⭐ 为什么必须是公开的</b>：注册发生在"还没有 token"的阶段。
     * 若本接口要求登录，注册页就无法渲染学校下拉框 ——
     * 而学校是注册的必填项（内容围墙，FR-ACC-003），
     * 这会导致<b>新用户完全无法注册</b>。
     *
     * <p><b>无需在 {@code WebConfig} 的排除清单里加例外</b>：
     * 本方法没有标三级鉴权注解，{@code AuthInterceptor} 会自动放行
     * （见其 {@code preHandle} 的实现）。排除清单只放"非业务接口"（如静态资源、文档页）。
     */
    @Operation(summary = "查询已启用学校列表（公开）",
            description = """
                    返回注册页下拉框所需的学校列表。**未登录可访问**。

                    **⭐ 为什么必须公开**：注册发生在"还没有 token"的阶段。
                    若本接口要求登录，注册页无法渲染学校下拉框，
                    而学校是注册必填项（内容围墙）—— 那会导致**新用户完全无法注册**。

                    **为什么返回 `[{id, name}]` 而不是字符串数组**：
                    为将来的实体化预留 `id`。前端 `el-select` 用 `value=id` / `label=name` 即可。
                    现在就返回字符串数组，将来改成实体表会让前端返工。

                    **⚠️ 当前 `id` 是配置顺序的 1-based 稳定序号**（学校还来自静态配置，
                    没有独立数据表）。待 `school` 表建好后改为真实主键，**响应结构不变** ——
                    这正是返回对象数组的价值。前端只应把它当"选中值"回传，不要对数值做假设。
                    """)
    @GetMapping("/schools")
    public Result<List<SchoolResponse>> listSchools() {
        return Result.success(schoolService.listEnabledSchools());
    }
}
