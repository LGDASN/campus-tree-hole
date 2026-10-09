package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增学校请求 —— 对应 {@code POST /admin/schools}（《接口文档.md》3.12.3）。
 *
 * <p><b>⭐ {@link #reason} 为什么是必填的（本节相对早期版本的修正）</b>：
 * {@code operation_log.reason} 在数据库中<b>是 {@code NOT NULL}</b>
 * （"无理由的处置等于无法追责"），而 3.12.3 的设计思路也明确要求
 * "本接口必须记入操作日志（含前后快照）"。
 * <b>原请求结构里没有 reason，那样既写不出一致口径的日志，也无从追责</b>。
 *
 * <p>这不是本接口独有的约定 —— 3.11.2（禁言/封禁）同样强制要求 {@code reason}，
 * 理由都是"影响用户或内容范围的操作必须可追溯"。
 * <b>新增学校会扩大可注册范围</b>，属于影响内容围墙边界的操作。
 *
 * <p><b>⚠️ 唯一性校验前会先 {@code trim()}</b>：
 * {@code "演示大学"} 与 {@code "演示大学 "}（尾部空格）若被视为两所学校，
 * 会导致注册时用户选了一个、服务端匹配到另一个，且这类问题在测试中极难发现。
 */
@Data
public class SchoolCreateRequest {

    /** 学校名称，1-128 字符（与 {@code school.name VARCHAR(128)} 一致） */
    @NotBlank(message = "请输入学校名称")
    @Size(max = 128, message = "学校名称不能超过 128 个字符")
    private String name;

    /**
     * 操作理由（必填，最长 500 字）。
     *
     * <p>写入 {@code operation_log.reason}；长度与数据库列一致（500）。
     */
    @NotBlank(message = "请填写操作理由")
    @Size(max = 500, message = "操作理由不能超过 500 字")
    private String reason;
}
