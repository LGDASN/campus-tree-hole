package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.LikeRecord;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 点赞与收藏 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 本 Mapper 的核心用法：靠唯一索引实现幂等，而不是"先查后插"</b>
 *
 * <p>去重由 {@code uk_user_target_type(user_id, target_type, target_id, type)} 保证。
 * 因此并发重复点赞时，第二次 {@code insert} 会抛 {@code DuplicateKeyException}，
 * Service 层捕获后<b>返回幂等成功而非报错</b>（用户连点两下不该看到错误提示）：
 *
 * <pre>{@code
 * try {
 *     likeRecordMapper.insert(record);
 *     postMapper.update(null, new LambdaUpdateWrapper<Post>()
 *             .eq(Post::getId, postId).setSql("like_count = like_count + 1"));
 * } catch (DuplicateKeyException e) {
 *     // 已经点过赞了 —— 这是正常情况，不是错误
 *     log.debug("重复点赞，忽略：userId={}, targetId={}", userId, postId);
 * }
 * }</pre>
 *
 * <p><b>⚠️ 去重键必须是 {@code user_id}，不能换成匿名身份 ID</b>（BR-024）——
 * 否则换个帖子拿到新身份就能重复点赞，热度排序立刻失真。
 *
 * <p><b>⚠️ 取消点赞同样要判断受影响行数</b>：只有真的删掉了记录才减计数，
 * 否则会出现"取消两次 → 计数减两次"的脏数据。
 */
public interface LikeRecordMapper extends BaseMapper<LikeRecord> {
/**
     * 统计"我收藏 / 我点赞"的**仍然可见**的帖子数（个人主页统计，3.1.4）。
     *
     * <p><b>⭐⭐ 为什么不能直接 {@code selectCount}</b>：{@code like_record} 的行不会随帖子
     * 删除而清理（软删除只改 {@code post.deleted_at}）。直接数行数会出现
     * **"收藏 3 条、列表却是空的"** —— 用户只会认为功能坏了。
     * 因此计数与列表必须用**同一套可见性条件**（{@code published} + 未删除 + 未销毁）。
     */
    @Select("SELECT COUNT(*) FROM like_record lr "
            + "INNER JOIN post p ON p.id = lr.target_id "
            + "WHERE lr.user_id = #{userId} AND lr.target_type = 'post' AND lr.type = #{type} "
            + "AND p.deleted_at IS NULL AND p.status = 'published' AND p.destroyed_at IS NULL")
    long countVisibleByType(@Param("userId") Long userId, @Param("type") String type);
}