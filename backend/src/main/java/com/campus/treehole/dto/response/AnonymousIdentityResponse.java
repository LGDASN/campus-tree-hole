package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 匿名身份响应 —— 对应 {@code GET /anonymous/identity}（3.3.1）
 * 与 {@code POST /anonymous/identity/regenerate}（3.3.2），两者结构相同。
 *
 * <p><b>⭐ 本类刻意只有 5 个字段，绝不能多出 {@code userId}</b>：
 * 这是"前台匿名"承诺的最后一环 —— 只要响应里有真实用户 ID，
 * 任何看到响应的人（用户自己、抓包工具、前端日志）都能把匿名昵称与真人对应起来。
 * {@code AuthService} 返回的 {@code IdentityView} 已从类型上拿不到 {@code userId}，
 * 本类再做一次收口。
 *
 * <p><b>⚠️ 改动本类字段前先看接口文档 3.3.1 的响应结构</b>。
 */
@Data
public class AnonymousIdentityResponse {

    /**
     * 匿名身份 ID。
     *
     * <p><b>⚠️ 候选身份（发布前预览）时为 {@code null}</b> ——
     * 此时身份尚未落库（见 3.3.1 设计思路：避免反复"换一个"产生垃圾记录）。
     * 前端拿到 {@code null} 时，发帖不必回传该字段，服务端会重新生成。
     */
    private Long anonymousIdentityId;

    /** 展示用随机昵称（如"今晚的橘猫"） */
    private String displayName;

    /**
     * 匿名头像种子（如 {@code "a123-ab3k9f2c"}）。
     *
     * <p><b>前端据此本地生成几何图形</b>，服务端不存也不传任何图片 ——
     * 本项目不接受头像上传，从源头上排除"头像泄露身份"的可能。
     */
    private String avatarSeed;

    /** 作用域：{@code post}（贴抛，默认）/ {@code daily}（日抛） */
    private String scope;

    /**
     * 失效时间。
     *
     * <p>{@code daily} 为当天 23:59:59；{@code post} 为 {@code null}（随帖子生命周期）。
     */
    private LocalDateTime expireAt;
}
