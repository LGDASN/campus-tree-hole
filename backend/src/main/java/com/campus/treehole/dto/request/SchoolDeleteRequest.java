package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 删除学校请求 —— {@code DELETE /admin/schools/{id}}。
 *
 * <p><b>⭐⭐ 只允许删除"没有任何用户与帖子"的学校</b>：
 * {@code user.school} / {@code post.school} 存的是名称字符串，
 * 删除仍被引用的学校会让历史数据指向一个不存在的名字。
 * 对仍在使用的学校，正确操作是<b>停用</b>（可恢复，且不影响存量数据）。
 *
 * <p><b>⚠️ 也不允许删除最后一所启用中的学校</b>：白名单为空会让所有注册被拒。
 */
@Data
public class SchoolDeleteRequest {

    /** 操作理由（必填，写入操作日志） */
    @NotBlank(message = "请填写操作理由")
    @Size(max = 500, message = "操作理由不能超过 500 字")
    private String reason;
}
