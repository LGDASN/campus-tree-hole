package com.campus.treehole.enums;

import lombok.Getter;

import java.util.Set;

/**
 * 帖子状态机 —— 对应 {@code post.status}，{@code comment.status} 复用同一套取值
 *
 * <p>取值来源：《数据库设计.md》第三节（唯一事实源）。
 *
 * <p><b>状态流转</b>：
 * <pre>
 *   draft ──▶ pending ──通过──▶ published ──TTL到期──▶ destroyed
 *               │                  │
 *               └──拒绝──▶ deleted  ├──作者删除────────▶ deleted
 *                                  ├──作者设为仅自己──▶ self_only
 *                                  └──管理端屏蔽──────▶ blocked ──恢复──▶ published
 * </pre>
 *
 * <p><b>⭐ 三个最容易写错的地方</b>：
 * <ol>
 *   <li><b>{@link #PENDING} 与 {@link #BLOCKED} 必须排除在 TTL 销毁扫描之外</b>
 *       —— 它们是审核证据，若因到期被删会导致"违规内容消失、举报无法处理"。
 *       扫描条件应为 {@code status NOT IN ('pending','blocked')}（见《开发流程文档.md》阶段四）。</li>
 *   <li><b>{@link #BLOCKED} 对作者本人仍可见</b>，对其他用户不可见 ——
 *       前端靠 {@code isAuthor} 判断，后端详情接口不能一律返回 20002。</li>
 *   <li><b>{@link #DESTROYED} 的查询应返回 {@code 20002} 而非 {@code 10004}</b>
 *       —— "内容已销毁"与"内容不存在"是两种语义，前者需要给用户明确解释。</li>
 * </ol>
 */
@Getter
public enum PostStatus {

    /** 草稿：仅作者可见，未提交审核 */
    DRAFT("draft", "草稿"),

    /** 待审：命中拦截级敏感词或 AI 高风险，等待人工处置 */
    PENDING("pending", "审核中"),

    /** 已发布：正常展示 */
    PUBLISHED("published", "已发布"),

    /** 仅自己可见：作者主动设置，不进公开列表 */
    SELF_ONLY("self_only", "仅自己可见"),

    /** 已屏蔽：管理端处置结果，作者仍可见、他人不可见 */
    BLOCKED("blocked", "已屏蔽"),

    /** 已销毁：TTL 到期自动销毁，内容不可恢复 */
    DESTROYED("destroyed", "已销毁"),

    /** 已删除：作者主动删除或审核拒绝 */
    DELETED("deleted", "已删除");

    /** ⭐ 公开列表可见的状态（四层过滤链第 ③ 层的依据） */
    private static final Set<PostStatus> PUBLICLY_VISIBLE = Set.of(PUBLISHED);

    /** ⭐ 暂停 TTL 销毁计时的状态：这些内容是审核证据，不能被定时任务删掉 */
    private static final Set<PostStatus> TTL_EXEMPT = Set.of(PENDING, BLOCKED);

    private final String code;
    private final String label;

    PostStatus(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 是否可在公开信息流中展示 */
    public boolean isPubliclyVisible() {
        return PUBLICLY_VISIBLE.contains(this);
    }

    /** 是否暂停 TTL 销毁（审核中 / 已屏蔽） */
    public boolean isTtlExempt() {
        return TTL_EXEMPT.contains(this);
    }

    /** 是否已终结（不可再编辑、不可再互动） */
    public boolean isTerminal() {
        return this == DESTROYED || this == DELETED;
    }

    public static PostStatus fromCode(String code) {
        for (PostStatus v : values()) {
            if (v.code.equals(code)) {
                return v;
            }
        }
        return null;
    }
}
