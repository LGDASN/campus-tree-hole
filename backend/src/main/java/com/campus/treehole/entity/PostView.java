package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 浏览记录（{@code post_view}）—— "常逛的帖子"的数据源（《接口文档.md》3.1.10）。
 *
 * <h2>⭐ 为什么单独建表，而不是给 {@code post} 加一列 {@code view_count}</h2>
 * <ol>
 *   <li><b>需求是"我常逛哪些帖子"</b>——这是<b>人 × 帖</b>的二元关系；给 {@code post} 加列只能记
 *       "全站总浏览量"，做不出个人榜单。</li>
 *   <li><b>天然幂等</b>：{@code (user_id, post_id)} 唯一索引 + 原子自增，
 *       同一条刷新 10 次也只有一行、计数 +10，不会产生 10 行垃圾数据。</li>
 *   <li><b>不污染内容表</b>：浏览量属于行为数据，写它不该影响帖子的读写热点。</li>
 * </ol>
 *
 * <h2>⚠️ 隐私约束</h2>
 * <p>本表是<b>"谁看过什么"</b>——比帖子内容更敏感。因此：
 * <ul>
 *   <li>只对本人在登录态下开放（{@code GET /user/recent-posts}），<b>绝不出现在任何公开响应</b>；</li>
 *   <li>列表里<b>不返回 {@code user_id}</b>，只返回帖子卡片字段；</li>
 *   <li>不做"谁看过我的帖子"这类反向查询 —— 那等于给作者提供了追踪读者的工具。</li>
 * </ul>
 */
@Data
@TableName("post_view")
public class PostView {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 浏览者（真实用户 ID；只在"我自己的"查询里使用，不对外返回） */
    private Long userId;

    /** 被浏览的帖子 ID */
    private Long postId;

    /** 累计浏览次数 —— "常逛"的主排序字段 */
    private Integer viewCount;

    /** 最近一次浏览时间 —— 同次数时的次级排序（最近去过的排前面） */
    private LocalDateTime lastViewedAt;

    /** 首次浏览时间 */
    private LocalDateTime createdAt;
}
