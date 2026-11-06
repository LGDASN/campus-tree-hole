package com.campus.treehole.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 处置理由模板项 —— {@code GET /audit/reasons}（3.8.4）的单条。
 *
 * <p><b>⭐ 只有 {@code code} 与 {@code name} 两个字段</b>：
 * 接口的用途是"让审核员选一个理由"，<b>多返回的字段都是前端用不上的噪音</b>。
 * 例如"这个理由适用于哪些处置结果"看起来有用，
 * 但一旦前端拿它做自动过滤，运营调整口径时就得同时改后端规则 ——
 * <b>反而把"由后端返回模板"的初衷（口径可调整）给锁死了</b>。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuditReasonResponse {

    /**
     * 理由编码（存库用，如 {@code abuse}）。
     *
     * <p>⚠️ 它是 {@code audit_task.reason} 的首段（{@code code|detail}），
     * 也是治理统计的分组键 —— <b>因此一旦上线就不可随意改名</b>，
     * 改编码会让历史统计断开。要调整表述请改 {@link #name}。
     */
    private String code;

    /** 理由中文名（给审核员与作者看，可随运营口径调整） */
    private String name;
}
