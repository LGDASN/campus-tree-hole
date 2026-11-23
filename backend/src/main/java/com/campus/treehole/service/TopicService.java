package com.campus.treehole.service;

import com.campus.treehole.dto.request.TopicCreateRequest;
import com.campus.treehole.dto.request.TopicUpdateRequest;
import com.campus.treehole.dto.response.TopicAdminItemResponse;
import com.campus.treehole.dto.response.TopicItemResponse;

import java.util.List;

/**
 * 话题服务 —— 首页右栏「热门话题」的数据源（3.4.8）与运营管理（3.11.x）。
 *
 * <h2>⭐⭐ 为什么要把它做成"服务 + 实体"，而不是继续现算</h2>
 * 早期话题榜单是"按情绪标签的帖子数现算"：能看，但**运营完全插不上手** ——
 * 改不了名字、调不了顺序、下不掉话题、更没法新增；也没有"删掉一个话题会影响什么"的概念。
 * 引入 {@code topic} 实体后，这些全部变成数据库里的状态（{@code enabled} / {@code sort_order} / {@code deleted_at}）。
 *
 * <h2>⚠️ 删除的硬约束</h2>
 * <b>绑定标签且该标签下仍有帖子的话题不允许删除</b>，只能隐藏。
 * 理由是：删掉一个还有内容的话题，会让这些内容失去分组入口，
 * 而用户看到的是"话题没了、帖子还在"——比"话题被隐藏"更让人困惑。
 */
public interface TopicService {

    /**
     * 用户端话题榜：**只返回启用的**话题，按 {@code sort_order} 倒序，附带最近 7 天的帖子数。
     *
     * <p><b>⭐ 计数按**本校**统计</b>（与首页信息流同一道围墙）：`school` 未登录时必传，
     * 否则会变成"右栏显示全平台 30 条，点进去本校只有 2 条"。
     *
     * @param viewerUserId 访问者；{@code null} 为游客（此时 {@code school} 必传）
     * @param school       学校（围墙）
     * @param size         条数，默认 6、最大 20
     */
    List<TopicItemResponse> listPublic(Long viewerUserId, String school, Integer size);

    /** 管理端全量列表（含隐藏），带"全部帖子数"与"最近 7 天帖子数" */
    List<TopicAdminItemResponse> listForAdmin();

    /** 新建话题（编码/名称唯一；{@code emotionTag} 必须是合法枚举值） */
    TopicAdminItemResponse create(TopicCreateRequest request);

    /** 修改话题（名称 / 绑定标签 / 排序 / 显隐；**编码不可改**） */
    TopicAdminItemResponse update(Long id, TopicUpdateRequest request);

    /**
     * 删除话题（软删）。
     *
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 话题不存在 · {@code 10001} 该话题下仍有帖子（请改为隐藏）
     */
    void delete(Long id);
}
