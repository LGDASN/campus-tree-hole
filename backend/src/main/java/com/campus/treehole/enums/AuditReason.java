package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 处置理由模板 —— 对应 {@code GET /audit/reasons}（3.8.4）与处置入参 {@code reasonCode}（3.8.3）。
 *
 * <hr>
 *
 * <h2>⭐ 为什么做成模板而不是让审核员自由填写（文档 3.8.4 的论证）</h2>
 *
 * <p>自由文本会导致三种问题：
 * <ol>
 *   <li><b>作者收到的理由表述不一</b>，难以理解（"说话不合适" vs "包含人身攻击内容"）</li>
 *   <li><b>无法按理由统计</b> —— "屏蔽原因分布"这类治理看板做不出来</li>
 *   <li><b>审核员写理由耗时</b>，于是倾向于随便填</li>
 * </ol>
 *
 * <h2>⭐ 为什么 {@link #POINTING} 必须单独一条</h2>
 *
 * <p>指向特定个人的<b>点名 / 挂人</b>内容是本项目的合规红线
 * （BR-071，依据《网络暴力信息治理规定》第 19 条与"清朗"专项行动）。
 * 它必须作为<b>显式的处置理由</b>存在，审核员才能一眼找到它 ——
 * 若只能选"其他"，这类内容在统计里就消失了。
 *
 * <h2>⚠️ 为什么不建表而用枚举</h2>
 *
 * <p>文档说"模板由后端返回而非前端写死，便于运营调整口径"。
 * 后端返回这一点用枚举已满足；若要支持<b>在线增删模板</b>才需要建表。
 * 本项目模板是稳定口径（9 条，由合规要求决定），
 * <b>为一个不常变的字典建表会增加迁移与缓存成本</b>。
 * 将来若运营确需调整，再迁到 `audit_reason` 表并保持同一份 code。
 */
@Getter
public enum AuditReason {

    /** 人身攻击 / 辱骂 */
    ABUSE("abuse", "包含人身攻击/辱骂内容"),

    /** 网络霸凌 / 骚扰 */
    BULLYING("bullying", "包含网络霸凌/骚扰内容"),

    /** 色情低俗 */
    PORN("porn", "包含色情低俗内容"),

    /** 广告营销 */
    AD("ad", "包含广告营销内容"),

    /** 虚假信息 / 谣言 */
    RUMOR("rumor", "包含虚假信息/谣言"),

    /** 泄露他人隐私 */
    PRIVACY("privacy", "泄露他人隐私信息"),

    /** 违法违规（含涉政） */
    POLITICS("politics", "包含违法违规内容"),

    /**
     * ⭐ 点名 / 挂人 —— 合规红线，必须显式可选。
     *
     * <p>这类内容的特点是"内容本身可能不脏"，但<b>指向了具体的人</b>，
     * 会引发群体围攻。若归入"其他"，治理看板上就看不到它。
     */
    POINTING("pointing", "包含指向特定个人的点名/挂人信息"),

    /** 其他（需补充说明） */
    OTHER("other", "其他（请补充说明）");

    private final String code;
    private final String name;

    AuditReason(String code, String name) {
        this.code = code;
        this.name = name;
    }

    /** 按 code 查找；找不到返回 {@code null}（调用方据此报 10001） */
    public static AuditReason fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (AuditReason v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }

    /** 取理由名称；未知 code 原样返回（用于回显历史数据，不抛异常） */
    public static String nameOf(String code) {
        AuditReason v = fromCode(code);
        return v == null ? code : v.name;
    }
}
