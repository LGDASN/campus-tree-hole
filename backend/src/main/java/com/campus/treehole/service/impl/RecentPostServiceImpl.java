package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.dto.response.RecentPostItemResponse;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.PostView;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.PostViewMapper;
import com.campus.treehole.service.RecentPostService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 浏览记录服务实现 —— "常逛的帖子"（《接口文档.md》3.1.10）。
 *
 * <p><b>⭐⭐ 实现要点</b>：
 * <ol>
 *   <li><b>记录用 upsert</b>（{@code ON DUPLICATE KEY UPDATE}），并发下不会插重复行、
 *       也不会因唯一键冲突报错；</li>
 *   <li><b>列表先取浏览记录、再批量取帖子</b>（不 JOIN）：与 3.1.6 / 3.1.8 同一套做法，
 *       查询次数固定为 3 次（记录 / 帖子 / 昵称），与列表长度无关；</li>
 *   <li><b>必须过滤不可见帖子</b>：用户点开一条之后它被屏蔽/销毁，若还留在"常逛"里，
 *       点进去就是 {@code 20002} —— 与收藏列表同一条纪律；</li>
 *   <li><b>多取冗余再截取</b>：被过滤掉若干条后仍要凑够 {@code size} 条，
 *       否则会出现"明明有更多却只剩两条"。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RecentPostServiceImpl implements RecentPostService {

    private final PostViewMapper postViewMapper;
    private final PostMapper postMapper;
    private final AnonymousIdentityMapper identityMapper;

    /** 默认/最大条数（侧栏小部件，5 条足够） */
    private static final int DEFAULT_SIZE = 5;
    private static final int MAX_SIZE = 20;

    /** 摘要长度 */
    private static final int SNIPPET_LENGTH = 40;

    @Override
    public void recordView(Long userId, Long postId) {
        if (userId == null || postId == null) {
            return; // 游客不记录：没有"我"就没有"我的常逛"
        }
        postViewMapper.recordView(userId, postId);
    }

    @Override
    public List<RecentPostItemResponse> listRecent(Long userId, Integer size) {
        int limit = normalizeSize(size);

        // ---- 1. 取浏览记录（按次数倒序，次数相同看最近时间）----
        //    ⭐ 多取 3 倍冗余：后面要过滤掉不可见的帖子，不够一屏时不必让用户再翻
        int rawLimit = Math.min(limit * 3, MAX_SIZE * 3);
        List<PostView> views = postViewMapper.selectList(new LambdaQueryWrapper<PostView>()
                .eq(PostView::getUserId, userId)
                .orderByDesc(PostView::getViewCount)
                .orderByDesc(PostView::getLastViewedAt)
                .last("LIMIT " + rawLimit));
        if (views.isEmpty()) {
            return List.of();
        }

        // ---- 2. 批量取帖子（MP 自动过滤 deleted_at）----
        List<Long> postIds = views.stream().map(PostView::getPostId).distinct().toList();
        Map<Long, Post> postById = new HashMap<>();
        for (Post p : postMapper.selectBatchIds(postIds)) {
            postById.put(p.getId(), p);
        }

        // ---- 3. 过滤不可见（只留 published 且未销毁标记）----
        List<RecentPostItemResponse> result = new ArrayList<>(limit);
        List<Long> identityIds = new ArrayList<>();
        List<PostView> kept = new ArrayList<>();
        for (PostView v : views) {
            Post p = postById.get(v.getPostId());
            // ⭐ 到期即不可见：与首页同一口径（不依赖销毁任务是否跑过）
            boolean expired = p != null && p.getDestroyAt() != null
                    && p.getDestroyAt().isBefore(java.time.LocalDateTime.now());
            if (p == null
                    || !PostStatus.PUBLISHED.getCode().equals(p.getStatus())
                    || p.getDestroyedAt() != null
                    || expired) {
                continue;
            }
            kept.add(v);
            if (p.getAnonymousIdentityId() != null) {
                identityIds.add(p.getAnonymousIdentityId());
            }
            if (kept.size() >= limit) {
                break;
            }
        }
        if (kept.isEmpty()) {
            return List.of();
        }

        // ---- 4. 批量取昵称（只 select display_name 一列，不读 user_id）----
        Map<Long, String> nameByIdentity = new HashMap<>();
        if (!identityIds.isEmpty()) {
            for (AnonymousIdentity ai : identityMapper.selectList(
                    new LambdaQueryWrapper<AnonymousIdentity>()
                            .select(AnonymousIdentity::getId, AnonymousIdentity::getDisplayName)
                            .in(AnonymousIdentity::getId, identityIds))) {
                nameByIdentity.put(ai.getId(), ai.getDisplayName());
            }
        }

        // ---- 5. 组装（顺序即 1 的排序，不重排）----
        for (PostView v : kept) {
            Post p = postById.get(v.getPostId());
            RecentPostItemResponse item = new RecentPostItemResponse();
            item.setPostId(p.getId());
            item.setDisplayName(nameByIdentity.get(p.getAnonymousIdentityId()));
            item.setTitle(p.getTitle());
            item.setContentSnippet(snippet(p.getContent()));
            item.setViewCount(v.getViewCount());
            item.setLastViewedAt(v.getLastViewedAt());
            result.add(item);
        }
        return result;
    }

    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return DEFAULT_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }

    private String snippet(String content) {
        if (content == null) {
            return "";
        }
        String s = content.replaceAll("\\s+", " ").trim();
        return s.length() <= SNIPPET_LENGTH ? s : s.substring(0, SNIPPET_LENGTH) + "…";
    }
}
