package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 修改学校名称请求 —— {@code PUT /admin/schools/{id}}。
 *
 * <p><b>⭐⭐ 为什么改名要带 {@code reason}</b>：{@code operation_log.reason} 是
 * {@code NOT NULL}，而改名会改变"这所学校叫什么"，属于内容围墙配置的变更，
 * 必须能回答"谁在什么时候、为什么改的"。
 *
 * <p><b>⚠️ 有用户或帖子的学校不允许改名</b>：{@code user.school} / {@code post.school}
 * 存的是<b>名称字符串</b>而不是外键（数据库设计的历史取舍）。
 * 直接改名会让历史数据指向一个不存在的学校名 —— 这种断裂不会报错，
 * 只会让"按学校筛选/统计"时数据悄悄对不上。
 */
@Data
public class SchoolUpdateRequest {

    /** 新学校名称（1-128 字符，全局唯一） */
    @NotBlank(message = "请输入学校名称")
    @Size(max = 128, message = "学校名称不能超过 128 个字符")
    private String name;

    /** 操作理由（必填，写入操作日志） */
    @NotBlank(message = "请填写操作理由")
    @Size(max = 500, message = "操作理由不能超过 500 字")
    private String reason;
}
