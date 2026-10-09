package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 启用 / 停用学校请求 —— 对应 {@code PUT /admin/schools/{id}/status}（《接口文档.md》3.12.4）。
 *
 * <p><b>⭐ {@link #reason} 为什么是必填的（本节相对早期版本的修正）</b>：
 * 与 3.12.3 同理 —— {@code operation_log.reason} 是 {@code NOT NULL}，
 * 且 3.12.4 的设计思路要求记入操作日志。
 *
 * <p><b>停用学校会缩小可注册范围</b>，是<b>本模块风险最高的操作</b>
 * （停用最后一所会让全站注册瘫痪）。这类操作尤其需要留下"谁、什么时候、为什么"。
 */
@Data
public class SchoolStatusRequest {

    /** {@code true} 启用 / {@code false} 停用 */
    @NotNull(message = "请指定启用或停用")
    private Boolean enabled;

    /** 操作理由（必填，最长 500 字）—— 写入 {@code operation_log.reason} */
    @NotBlank(message = "请填写操作理由")
    @Size(max = 500, message = "操作理由不能超过 500 字")
    private String reason;
}
