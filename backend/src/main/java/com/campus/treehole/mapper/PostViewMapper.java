package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.PostView;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * 浏览记录 Mapper（{@code post_view}）。
 *
 * <p><b>⭐ 记一次浏览 = 一条 upsert 语句</b>：
 * {@code INSERT ... ON DUPLICATE KEY UPDATE} 靠 {@code uk_user_post} 唯一索引完成，
 * <b>不用"先查再插/更新"</b> —— 那在并发下会插入重复行或抛唯一键冲突，
 * 而浏览记录这种"高频、失败也不重要"的写入最忌讳为此报错。
 *
 * <p>⚠️ 这里手写 SQL 而不是 {@code LambdaUpdateWrapper}：MySQL 的
 * {@code ON DUPLICATE KEY UPDATE} 没有对应的 MyBatis-Plus API，
 * 属于《项目结构文档》允许的"显式 SQL"场景（与 {@code PostMapper} 的聚合查询同理）。
 */
public interface PostViewMapper extends BaseMapper<PostView> {

    /**
     * 记录一次浏览：首次插入，之后原子自增并刷新最近浏览时间。
     *
     * @return 受影响行数（插入=1，更新=2，MySQL 语义如此；调用方不依赖具体值）
     */
    @Insert("INSERT INTO post_view (user_id, post_id, view_count, last_viewed_at) "
            + "VALUES (#{userId}, #{postId}, 1, NOW(3)) "
            + "ON DUPLICATE KEY UPDATE view_count = view_count + 1, last_viewed_at = NOW(3)")
    int recordView(@Param("userId") Long userId, @Param("postId") Long postId);
}
