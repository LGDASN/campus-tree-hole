package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.dto.request.TopicCreateRequest;
import com.campus.treehole.dto.request.TopicUpdateRequest;
import com.campus.treehole.dto.response.TopicAdminItemResponse;
import com.campus.treehole.dto.response.TopicItemResponse;
import com.campus.treehole.entity.Topic;
import com.campus.treehole.enums.EmotionTag;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.TopicMapper;
import com.campus.treehole.service.TopicService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 话题服务实现（3.4.8 用户端 / 3.11.x 管理端）。
 *
 * <p><b>⭐⭐ 榜单计数的口径</b>：话题的数字 = **绑定标签**下"最近 7 天、已发布、未删除、未销毁"的帖子数。
 * 与热门帖子同一时间窗，避免出现"话题说有 20 条、点进去只有 2 条"（老帖子早已不在信息流里）。
 *
 * <p><b>⚠️ 删除校验用"全部帖子数"而不是"最近 7 天数"</b>：
 * 若用 7 天口径，会出现"榜单显示 0 条，却因为有一条三个月前的帖子而删不掉"的费解情况。
 * 两个数字故意分开（见 {@code TopicAdminItemResponse}）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopicServiceImpl implements TopicService {

    private final TopicMapper topicMapper;
    private final PostMapper postMapper;
    private final com.campus.treehole.mapper.UserMapper userMapper;

    /** 榜单时间窗（与热门帖子保持一致） */
    private static final int WINDOW_DAYS = 7;

    private static final int DEFAULT_SIZE = 6;
    private static final int MAX_SIZE = 20;

    @Override
    public List<TopicItemResponse> listPublic(Long viewerUserId, String school, Integer size) {
        int limit = normalizeSize(size);
        // ⭐ 与首页信息流同一道围墙：计数必须限定本校，否则会出现"右栏 30 条、点进去 2 条"
        String wall = resolveSchoolWall(viewerUserId, school);
        List<Topic> topics = topicMapper.selectList(new LambdaQueryWrapper<Topic>()
                .eq(Topic::getEnabled, 1)
                .orderByDesc(Topic::getSortOrder)
                .orderByAsc(Topic::getId)
                .last("LIMIT " + limit));
        if (topics.isEmpty()) {
            return List.of();
        }

        // 一次性取各标签在时间窗内的帖子数，避免逐话题查询
        Map<String, Long> countByTag = countRecentByTag(wall);

        List<TopicItemResponse> result = new ArrayList<>(topics.size());
        for (Topic t : topics) {
            TopicItemResponse item = new TopicItemResponse();
            item.setTag(t.getCode());
            item.setLabel(t.getName());
            item.setEmotionTag(t.getEmotionTag());
            item.setCount(t.getEmotionTag() == null
                    ? 0 : countByTag.getOrDefault(t.getEmotionTag(), 0L).intValue());
            result.add(item);
        }
        return result;
    }

    @Override
    public List<TopicAdminItemResponse> listForAdmin() {
        List<Topic> topics = topicMapper.selectList(new LambdaQueryWrapper<Topic>()
                .orderByDesc(Topic::getSortOrder)
                .orderByAsc(Topic::getId));
        Map<String, Long> recent = countRecentAllSchools();
        Map<String, Long> total = new HashMap<>();
        for (Topic t : topics) {
            if (t.getEmotionTag() != null && !total.containsKey(t.getEmotionTag())) {
                total.put(t.getEmotionTag(), postMapper.countByEmotionTag(t.getEmotionTag()));
            }
        }
        List<TopicAdminItemResponse> result = new ArrayList<>(topics.size());
        for (Topic t : topics) {
            result.add(toAdminItem(t, recent, total));
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TopicAdminItemResponse create(TopicCreateRequest request) {
        String code = request.getCode().trim();
        String name = request.getName().trim();
        ensureCodeFree(code, null);
        ensureNameFree(name, null);
        String emotionTag = normalizeEmotionTag(request.getEmotionTag());

        Topic topic = new Topic();
        topic.setCode(code);
        topic.setName(name);
        topic.setEmotionTag(emotionTag);
        topic.setSortOrder(request.getSortOrder() == null ? 0 : request.getSortOrder());
        topic.setEnabled(Boolean.FALSE.equals(request.getEnabled()) ? 0 : 1);
        topic.setCreatedAt(LocalDateTime.now());
        topicMapper.insert(topic);
        log.info("新建话题：id={}, code={}, name={}, tag={}", topic.getId(), code, name, emotionTag);
        return toAdminItem(topic, countRecentAllSchools(), Map.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TopicAdminItemResponse update(Long id, TopicUpdateRequest request) {
        Topic topic = topicMapper.selectById(id);
        if (topic == null) {
            throw new BizException(com.campus.treehole.common.exception.ErrorCode.NOT_FOUND, "话题不存在");
        }
        if (request.getName() != null) {
            String name = request.getName().trim();
            ensureNameFree(name, id);
            topic.setName(name);
        }
        if (request.getEmotionTag() != null) {
            // 空串 = 解绑（变成纯展示话题）
            topic.setEmotionTag(request.getEmotionTag().isBlank()
                    ? null : normalizeEmotionTag(request.getEmotionTag()));
        }
        if (request.getSortOrder() != null) {
            topic.setSortOrder(request.getSortOrder());
        }
        if (request.getEnabled() != null) {
            topic.setEnabled(request.getEnabled() ? 1 : 0);
        }
        topic.setUpdatedAt(LocalDateTime.now());
        topicMapper.updateById(topic);
        log.info("修改话题：id={}, name={}, enabled={}, sort={}",
                id, topic.getName(), topic.getEnabled(), topic.getSortOrder());
        return toAdminItem(topic, countRecentAllSchools(), Map.of());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Topic topic = topicMapper.selectById(id);
        if (topic == null) {
            throw new BizException(com.campus.treehole.common.exception.ErrorCode.NOT_FOUND, "话题不存在");
        }
        // ⭐⭐ 删除前必须检测：该话题下是否还有帖子
        if (topic.getEmotionTag() != null) {
            long posts = postMapper.countByEmotionTag(topic.getEmotionTag());
            if (posts > 0) {
                throw new BizException(com.campus.treehole.common.exception.ErrorCode.PARAM_ERROR,
                        "该话题下仍有 " + posts + " 条帖子，不能删除；请改为「隐藏」");
            }
        }
        topicMapper.deleteById(id); // 软删（@TableLogic）
        log.info("删除话题：id={}, code={}（无关联帖子）", id, topic.getCode());
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /** 管理端"话题活跃度"用全平台口径（管理员关心的是整体，不是某个学校） */
    private Map<String, Long> countRecentAllSchools() {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : postMapper.countEmotionTagSince(
                LocalDateTime.now().minusDays(WINDOW_DAYS))) {
            map.put(String.valueOf(row.get("tag")), ((Number) row.get("cnt")).longValue());
        }
        return map;
    }

    private Map<String, Long> countRecentByTag(String school) {
        Map<String, Long> map = new HashMap<>();
        for (Map<String, Object> row : postMapper.countEmotionTagInWindow(
                school, LocalDateTime.now().minusDays(WINDOW_DAYS), 50)) {
            map.put(String.valueOf(row.get("tag")), ((Number) row.get("cnt")).longValue());
        }
        return map;
    }

    /** 与 {@code PostServiceImpl.resolveSchoolWall} 同一语义：登录用户取账号学校，游客必须传 */
    private String resolveSchoolWall(Long viewerUserId, String school) {
        if (viewerUserId == null) {
            if (school == null || school.isBlank()) {
                throw new BizException(ErrorCode.PARAM_ERROR, "未登录时需指定学校");
            }
            return school.trim();
        }
        var user = userMapper.selectById(viewerUserId);
        if (user == null || user.getSchool() == null || user.getSchool().isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "账号未设置学校");
        }
        return user.getSchool();
    }

    private TopicAdminItemResponse toAdminItem(Topic t, Map<String, Long> recent, Map<String, Long> total) {
        TopicAdminItemResponse item = new TopicAdminItemResponse();
        item.setId(t.getId());
        item.setCode(t.getCode());
        item.setName(t.getName());
        item.setEmotionTag(t.getEmotionTag());
        item.setSortOrder(t.getSortOrder());
        item.setEnabled(t.getEnabled() != null && t.getEnabled() == 1);
        item.setTotalPosts(t.getEmotionTag() == null
                ? 0L : total.containsKey(t.getEmotionTag())
                        ? total.get(t.getEmotionTag()) : postMapper.countByEmotionTag(t.getEmotionTag()));
        item.setRecentPosts(t.getEmotionTag() == null
                ? 0L : recent.getOrDefault(t.getEmotionTag(), 0L));
        item.setCreatedAt(t.getCreatedAt());
        item.setUpdatedAt(t.getUpdatedAt());
        return item;
    }

    private void ensureCodeFree(String code, Long excludeId) {
        Topic exist = topicMapper.selectOne(new LambdaQueryWrapper<Topic>()
                .eq(Topic::getCode, code).last("LIMIT 1"));
        if (exist != null && !exist.getId().equals(excludeId)) {
            throw new BizException(com.campus.treehole.common.exception.ErrorCode.PARAM_ERROR,
                    "话题编码已存在：" + code);
        }
    }

    private void ensureNameFree(String name, Long excludeId) {
        Topic exist = topicMapper.selectOne(new LambdaQueryWrapper<Topic>()
                .eq(Topic::getName, name).last("LIMIT 1"));
        if (exist != null && !exist.getId().equals(excludeId)) {
            throw new BizException(com.campus.treehole.common.exception.ErrorCode.PARAM_ERROR,
                    "话题名称已存在：" + name);
        }
    }

    /** 空值返回 null（= 不绑定标签）；非法值直接拒绝（这里是后台配置，静默回退会让人以为保存成功） */
    private String normalizeEmotionTag(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        EmotionTag tag = EmotionTag.fromCode(raw.trim());
        if (tag == null) {
            throw new BizException(com.campus.treehole.common.exception.ErrorCode.PARAM_ERROR,
                    "非法情绪标签：" + raw);
        }
        return tag.getCode();
    }

    private int normalizeSize(Integer size) {
        if (size == null || size <= 0) {
            return DEFAULT_SIZE;
        }
        return Math.min(size, MAX_SIZE);
    }
}
