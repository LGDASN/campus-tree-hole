package com.campus.treehole.dto.response;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 系统参数配置 —— {@code GET /admin/params}（3.11.4）。
 *
 * <p><b>⭐ 为什么参数要集中返回、前端不写死</b>：TTL 档位、限流阈值这类参数
 * <b>运营需要在试运行期间按实际情况调整</b>（比如发现发帖限制太严导致体验差，
 * 或太松导致刷屏）。集中管理避免"改一个参数要改多处代码"。
 *
 * <p><b>⚠️ {@code aiAuditThreshold} 与 AI 配置读的是<b>同一个值</b></b>：
 * 文档明确要求"两处读的是同一个值，改任意一处都生效，<b>不要做成两个独立的存储</b>"。
 * 因此本 DTO 的这个字段由 {@code AiProperties} 提供，不在这里另存一份。
 */
@Data
public class ParamConfigResponse {

    /** TTL 档位（秒），{@code 0} 表示永久 */
    private List<Integer> ttlOptions;

    /** 默认 TTL（必定是 {@link #ttlOptions} 里的一个） */
    private Integer defaultTtl;

    private LimitView postRateLimit;

    private LimitView commentRateLimit;

    private LimitView reportRateLimit;

    private LimitView searchRateLimit;

    private LimitView uploadRateLimit;

    private LimitView regenerateLimit;

    /** AI 审核阈值（与 {@code GET /ai/config} 的 {@code auditThreshold} 同源） */
    private BigDecimal aiAuditThreshold;

    /** 频率限制视图——按"窗口"返回，字段名与文档一致 */
    @Data
    public static class LimitView {

        /** 每小时上限（搜索/上传/重随机按分钟，文档用 perMinute；见服务层注释） */
        private Integer perHour;

        /** 每分钟上限（仅搜索等按分钟的限流使用） */
        private Integer perMinute;

        /** 每日上限（仅发帖使用，可为 null） */
        private Integer perDay;
    }
}