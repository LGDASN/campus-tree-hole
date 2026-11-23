package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 话题（{@code topic}）—— 首页右栏「热门话题」的**运营配置源**（3.4.8 / 3.11.x）。
 *
 * <h2>⭐ 为什么要有这张表，而不是继续从 {@code post.emotion_tag} 现算</h2>
 * 早期版本的话题榜单是"按情绪标签的帖子数现算"，这有三个绕不过去的问题：
 * <ol>
 *   <li><b>无法运营</b>：想改展示名、想调顺序、想下掉一个不合时宜的话题，都做不到；</li>
 *   <li><b>无法新增</b>：话题集合被写死成 10 个情绪标签；</li>
 *   <li><b>删除无法校验</b>：没有实体就没有"该话题下还有帖子"这个概念，删了也无从判断影响。</li>
 * </ol>
 * 有了实体之后，上面三件事都变成数据库里的状态：{@code enabled} 控制显隐、
 * {@code sort_order} 控制顺序、{@code deleted_at} 做软删。
 *
 * <h2>⚠️ 话题与帖子怎么关联</h2>
 * <b>不新增 {@code post.topic_id}</b>，而是让话题<b>绑定一个情绪标签</b>（{@code emotion_tag}）。
 * 理由：帖子本来就有情绪标签，用户发帖时已经选过；再让用户选一次"话题"是重复劳动，
 * 而且历史帖子没有话题字段会全部落空。
 * <p>因此"该话题下的帖子数" = 绑定标签的可见帖子数；{@code emotion_tag} 为空的话题是
 * <b>纯展示话题</b>（不参与筛选，也没有帖子，删除不受限）。
 */
@Data
@TableName("topic")
public class Topic {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 话题编码（唯一，接口/URL 用；只允许小写字母、数字、下划线、连字符） */
    private String code;

    /** 展示名（唯一，1-32 字） */
    private String name;

    /**
     * 绑定的情绪标签（可为 {@code null}）。
     *
     * <p>非空时：榜单计数、前端筛选都用它；<b>该标签下仍有帖子的话题不允许删除</b>。
     * <p>为空时：纯展示话题（计数恒 0，可随时删除）。
     */
    private String emotionTag;

    /** 排序权重：越大越靠前 */
    private Integer sortOrder;

    /** 是否在用户端展示（0=隐藏；隐藏不删除数据，随时可恢复） */
    private Integer enabled;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /** 软删除时间（有帖子的启用话题禁止删除，见 3.11.x 的删除校验） */
    @TableLogic
    private LocalDateTime deletedAt;
}
