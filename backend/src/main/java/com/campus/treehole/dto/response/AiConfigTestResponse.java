package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * AI 连通性自检结果 —— {@code POST /ai/config/test}。
 *
 * <p><b>⭐ 这不是"假装成功"的按钮</b>：后端会用当前配置真实发起一次极小的
 * chat/completions 请求（要求模型只回复 OK），并测出往返耗时。
 * 没有 Key、网络不通、额度耗尽时都会如实返回 {@code reachable=false} 与原因。
 *
 * <p><b>⚠️ 自检失败不等于系统故障</b>：AI 在本项目里是增强能力，
 * 失败只会降级为敏感词过滤，不影响发帖与审核。
 */
@Data
public class AiConfigTestResponse {

    /** 本次真实调用是否成功拿到模型回复 */
    private Boolean reachable;

    /** 结果说明（成功是"连通正常"，失败是具体原因，便于运维定位） */
    private String message;

    /** 往返耗时（毫秒）；未发起调用时为 0 */
    private Long latencyMs;

    /** 当前服务商标识（provider/model） */
    private String provider;

    /** 当前是否配置了 API Key */
    private Boolean apiKeyConfigured;
}
