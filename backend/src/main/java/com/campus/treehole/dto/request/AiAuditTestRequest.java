package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 内容识别试跑请求 —— {@code POST /ai/test-audit}。
 *
 * <p>长度上限与帖子正文一致（2000 字），避免管理端用超长文本刷爆 AI 额度。
 */
@Data
public class AiAuditTestRequest {

    /** 待检文本（1~2000 字） */
    @NotBlank(message = "请输入待检文本")
    @Size(max = 2000, message = "待检文本不能超过 2000 字")
    private String text;
}
