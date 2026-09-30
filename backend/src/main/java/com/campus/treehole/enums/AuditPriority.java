package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 审核优先级 —— 对应 {@code audit_task.priority}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>⭐⭐ 本枚举最重要的一点：绝不能直接 {@code ORDER BY priority}</b>
 *
 * <p>{@code priority} 在数据库里是 VARCHAR，按字符串排序会得到<b>字典序</b>：
 * <pre>
 *   high &lt; low &lt; medium &lt; urgent     ← 完全错误的顺序，且不报错，极其隐蔽
 * </pre>
 * 正确做法是用 MySQL 的 {@code FIELD()} 显式指定顺序：
 * <pre>{@code
 * ORDER BY FIELD(priority,'urgent','high','medium','low'), created_at ASC
 * }</pre>
 *
 * <p>本枚举的 {@link #getWeight()} 提供同样的顺序（urgent 最大），
 * 供 Java 侧排序使用；{@link #codesInOrder()} 供拼接 SQL 的 {@code FIELD()} 参数使用，
 * <b>避免把顺序硬编码在 XML 里导致两处不一致</b>。
 */
@Getter
public enum AuditPriority {

    /** 低 */
    LOW("low", "低", 1),

    /** 中（默认） */
    MEDIUM("medium", "中", 2),

    /** 高 */
    HIGH("high", "高", 3),

    /** 紧急（霸凌 / 涉政 / 隐私 / 自伤），需 15 分钟内响应 */
    URGENT("urgent", "紧急", 4);

    private final String code;
    private final String label;

    /** 排序权重：越大越紧急。用于 Java 侧比较，替代字符串比较 */
    private final int weight;

    AuditPriority(String code, String label, int weight) {
        this.code = code;
        this.label = label;
        this.weight = weight;
    }

    /** 是否紧急（需超时提醒） */
    public boolean isUrgent() {
        return this == URGENT;
    }

    /**
     * 按紧急程度降序返回全部 code —— 直接用于 SQL 的 {@code FIELD()} 参数。
     *
     * <pre>{@code
     * // Mapper XML 里这样用：
     * ORDER BY FIELD(priority, <foreach ...>), created_at ASC
     * }</pre>
     *
     * @return 形如 ["urgent","high","medium","low"]
     */
    public static String[] codesInOrder() {
        return new String[]{URGENT.code, HIGH.code, MEDIUM.code, LOW.code};
    }

    public static AuditPriority fromCode(String code) {
        for (AuditPriority v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
