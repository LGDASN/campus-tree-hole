package com.campus.treehole.service;

import com.campus.treehole.dto.response.RecentPostItemResponse;

import java.util.List;

/**
 * 浏览记录服务 —— "常逛的帖子"（《接口文档.md》3.1.10）。
 *
 * <p><b>⭐ 记录时机</b>：只有"通过详情页真正看到内容"才算一次浏览。
 * 列表滑动、搜索结果出现<b>都不算</b>（否则刷一遍首页就能把榜单刷满）。
 *
 * <p><b>⭐ 失败不阻断主流程</b>：记录失败只记日志 ——
 * 详情页打不开才是事故，"常逛"少一条不是。
 */
public interface RecentPostService {

    /**
     * 记录一次浏览（幂等：同人同帖只累加计数）。
     *
     * @param userId 浏览者；{@code null}（游客）时直接忽略
     * @param postId 帖子 ID
     */
    void recordView(Long userId, Long postId);

    /**
     * 我的"常逛"列表：按**浏览次数倒序**，次数相同按**最近浏览时间倒序**。
     *
     * <p><b>为什么用"次数"而不是"最近浏览"</b>：名字叫"常逛"——
     * 用户的心理预期是"我反复去的那几条"，而不是"我刚才点过的"。
     * 次数相同再看谁更近（否则一堆 1 次的帖子排序不稳定）。
     *
     * @param userId 当前用户（从登录态取，不接受外部传入他人 ID）
     * @param size   条数，默认 5、最大 20
     * @return 已过滤掉不可见帖子的列表（屏蔽/待审/销毁/删除都不会出现）
     */
    List<RecentPostItemResponse> listRecent(Long userId, Integer size);
}
