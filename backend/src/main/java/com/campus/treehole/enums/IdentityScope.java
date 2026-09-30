package com.campus.treehole.enums;

import lombok.Getter;

/**
 * 匿名身份作用域 —— 对应 {@code anonymous_identity.scope}
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <table border="1">
 *   <caption>贴抛 vs 日抛（FR-ANON-001 / 002）</caption>
 *   <tr><th></th><th>{@link #POST} 贴抛</th><th>{@link #DAILY} 日抛</th></tr>
 *   <tr><td>有效期</td><td>随帖子生命周期</td><td>当日 23:59:59（{@code expire_at}）</td></tr>
 *   <tr><td>稳定性</td><td>同一帖子内恒定，<b>跨贴重新随机</b></td><td>当日全站恒定，次日重新随机</td></tr>
 *   <tr><td>适用</td><td>发帖与评论（默认）</td><td>连续倾诉同一件事，避免每条都换身份</td></tr>
 * </table>
 *
 * <p><b>⚠️ 贴抛的"跨贴重随机"是硬要求</b>：若跨贴保持同一昵称，
 * 搜索昵称即可聚合一个人的全部发言，等于实名 —— 匿名产品最典型的设计失误。
 */
@Getter
public enum IdentityScope {

    /** 贴抛：身份绑定到单个帖子（{@code post_id} 非空） */
    POST("post", "贴抛"),

    /** 日抛：身份当日全站有效（{@code post_id} 为 NULL，靠 {@code expire_at} 控制） */
    DAILY("daily", "日抛");

    private final String code;
    private final String label;

    IdentityScope(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static IdentityScope fromCode(String code) {
        for (IdentityScope v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
