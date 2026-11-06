package com.campus.treehole.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 修改系统参数 —— {@code PUT /admin/params}（3.11.5）。
 *
 * <p><b>⭐⭐ 全部字段可选 = 部分更新</b>：与 AI 配置同理 ——
 * 若做成全量覆盖，管理员只想改默认 TTL 却没回传导限流值，
 * <b>限流会被重置成默认</b>，而"限流"这种参数一旦意外变化，
 * 用户侧立刻能感知（发不出帖）。
 *
 * <p><b>⚠️ 数值上下界必须在入口拦住</b>：见 {@code AdminServiceImpl} 的说明 ——
 * <b>误填 {@code 0} 等于禁言全站</b>，误填 {@code 999999} 等于没有限制。
 */
@Data
public class ParamConfigRequest {

    /**
     * TTL 档位（秒），<b>最多 5 个，且必须含 {@code 0}（永久）</b>。
     *
     * <p>⚠️ "必须含 0"由 Service 校验（数组内容检查，注解表达不了）。
     */
    @Size(max = 5, message = "TTL 档位最多 5 个")
    private List<Integer> ttlOptions;

    /**
     * 默认 TTL —— <b>必须是 {@code ttlOptions} 里的一个</b>。
     *
     * <p><b>⭐⭐ 这条校验最容易漏、后果最尴尬</b>：
     * 若默认值不在档位里，前端下拉框选不中它，
     * 用户会看到一个<b>"没有选中项"的 TTL 选择器</b> ——
     * 而这是配置之间的引用一致性，不会有任何报错提示。
     */
    private Integer defaultTtl;

    private LimitRequest postRateLimit;

    private LimitRequest commentRateLimit;

    private LimitRequest reportRateLimit;

    private LimitRequest searchRateLimit;

    private LimitRequest uploadRateLimit;

    private LimitRequest regenerateLimit;

    /** AI 审核阈值（0.1~1.0）—— 写入的是 {@code AiProperties}，与 AI 配置同源 */
    @DecimalMin(value = "0.1", message = "aiAuditThreshold 不能小于 0.1")
    @DecimalMax(value = "1.0", message = "aiAuditThreshold 不能大于 1.0")
    private BigDecimal aiAuditThreshold;

    /** 频率限制入参——{@code perHour} 与 {@code perMinute} 二选一（按场景） */
    @Data
    public static class LimitRequest {

        private Integer perHour;

        private Integer perMinute;

        private Integer perDay;
    }
}