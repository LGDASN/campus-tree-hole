package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 首页右栏「热门话题」列表项 —— {@code GET /posts/topics}（《接口文档.md》3.4.8）。
 *
 * <p><b>⭐ 本项目里"话题"就是情绪标签</b>：产品没有独立的"话题"实体
 * （那需要话题表、话题关注、话题页……），而情绪标签是**每帖都有、可点、可筛**的现成分组。
 * 把"最近 7 天发得最多的标签"当话题榜，用户点一下就能筛出同类内容 ——
 * <b>用已有维度做一个够用的功能，比新增一套话题体系更划算。</b>
 *
 * <p><b>⚠️ 不含 {@code none}（未标注）</b>：把"没有标签"当成一个"话题"出现在榜单里，
 * 用户点了只会看到一堆互不相关的内容 —— 这不是话题，是噪音。
 */
@Data
public class TopicItemResponse {

    /** 标签 code（前端拿它调 {@code GET /posts?emotionTag=xxx}） */
    private String tag;

    /** 标签中文名（后端给，避免前端各写一份字典） */
    private String label;

    /** ⭐ 话题绑定的情绪标签（前端用它筛帖子；null=纯展示话题，不可筛选） */
    private String emotionTag;

    /** 最近 7 天内该标签下的帖子数 */
    private Integer count;
}
