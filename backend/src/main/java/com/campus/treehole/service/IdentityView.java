package com.campus.treehole.service;

import com.campus.treehole.entity.AnonymousIdentity;

import java.time.LocalDateTime;

/**
 * 匿名身份结果 —— {@code AuthService.getOrCreateIdentity} 的返回值。
 *
 * <p><b>⭐ 为什么不让 Service 直接返回 {@code AnonymousIdentity} 实体</b>：
 * 实体里有 {@link AnonymousIdentity#getUserId()}（真实用户 ID），那是<b>全项目最敏感的字段</b>
 * （《数据库设计.md》第五章：`anonymous_identity.user_id` 仅服务端内部方法可读、接口层不暴露）。
 * 若 Service 直接返回实体，Controller 就得"小心地只取其中几个字段"——
 * <b>那是一个依赖调用方自觉的设计</b>，某天有人在 Controller 里顺手写了
 * {@code result.setUserId(identity.getUserId())} 就会破防，且评审时很难发现。
 *
 * <p>本类<b>只有三个对外字段，物理上装不下 {@code userId}</b>：
 * 调用方即使想泄露也拿不到。这与 {@code AuditPostVO} 用同样思路保护审核端是同一个套路
 * （见 {@code User} 实体注释中"本实体不得用于审核相关接口"的说明）。
 *
 * <p><b>⚠️ 本类会出现在接口响应里，改动字段前先看接口文档 3.3.1</b>。
 */
public class IdentityView {

    private final Long id;
    private final String displayName;
    private final String avatarSeed;
    private final String scope;
    private final LocalDateTime expireAt;

    private IdentityView(Long id, String displayName, String avatarSeed,
                         String scope, LocalDateTime expireAt) {
        this.id = id;
        this.displayName = displayName;
        this.avatarSeed = avatarSeed;
        this.scope = scope;
        this.expireAt = expireAt;
    }

    /** 由已落库的实体构造（贴内稳定命中、日抛复用、新建落库后） */
    public static IdentityView from(AnonymousIdentity e) {
        return new IdentityView(e.getId(), e.getDisplayName(), e.getAvatarSeed(),
                e.getScope(), e.getExpireAt());
    }

    /**
     * 由尚未落库的候选身份构造（{@code id} 为 {@code null}）。
     *
     * <p><b>⭐ 候选身份先不落库</b>（《接口文档.md》3.3.1 设计思路）：
     * 用户反复点"换一个"若每次都写库，会产生大量永远不会被使用的垃圾身份记录。
     * 真正写入发生在发帖时（阶段三）。
     */
    public static IdentityView candidate(String displayName, String avatarSeed, String scope) {
        return new IdentityView(null, displayName, avatarSeed, scope, null);
    }

    /**
     * 该身份是否已落库。
     *
     * <p>前端据此判断"回传 {@code anonymousIdentityId} 是否有效"——
     * 候选身份的 {@code id} 为 {@code null}，回传时服务端只能重新生成（无法查询）。
     */
    public boolean isPersisted() {
        return id != null;
    }

    public Long getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getAvatarSeed() {
        return avatarSeed;
    }

    public String getScope() {
        return scope;
    }

    public LocalDateTime getExpireAt() {
        return expireAt;
    }
}
