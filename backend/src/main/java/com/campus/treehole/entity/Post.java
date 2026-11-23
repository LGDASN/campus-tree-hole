package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 帖子 —— 对应表 {@code post}（见《数据库设计.md》第二章第 3 节）。
 *
 * <p><b>⭐ 本实体最重要的两点</b>：
 *
 * <p><b>① 没有 {@code userId} 字段，只有 {@link #anonymousIdentityId}。</b>
 * 这是刻意的设计（本项目的核心亮点）：把"一次泄露即全暴露"变成"需要突破两层独立防护"。
 * <b>任何人想给本实体加 {@code userId} 字段前，请先读《数据库设计.md》第五章第 1 节。</b>
 *
 * <p><b>② TTL 销毁的幂等性靠 {@link #destroyedAt} 做乐观锁</b>：
 * <pre>{@code
 * UPDATE post SET status='destroyed', destroyed_at=NOW(3)
 *  WHERE id=? AND destroyed_at IS NULL;
 * // 受影响行数=1 才表示"抢到销毁权"，据此决定是否继续删图片/隐藏评论
 * }</pre>
 * <b>禁止写成"先 SELECT 查状态再判断"</b> —— 那是并发下必然重复执行的写法
 * （会重复删图片、重复减计数）。见 T-TTL-004。
 *
 * <p><b>⚠️ TTL 扫描条件不能漏 {@code pending} 与 {@code blocked}</b>：
 * 这两种状态是审核证据，若因到期被删会导致"违规内容消失、举报无法处理"。
 * 正确条件：{@code status NOT IN ('pending','blocked')}。
 */
@Data
@TableName("post")
public class Post {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属学校（内容围墙依据，来自发帖人 user.school）—— 四层过滤链的第 ① 层 */
    private String school;

    /** ⭐ 匿名身份 ID（逻辑外键 → anonymous_identity.id）。<b>本表刻意不存 userId</b> */
    private Long anonymousIdentityId;

    /**
     * ⭐ 标题（≤60 字）。
     *
     * <p><b>为什么列表与热门区要展示标题而不是正文片段</b>：正文可能有 2000 字，
     * 列表里只能截断成一句"半截话"，用户无法判断值不值得点开；标题是**作者自己提炼的意图**，
     * 信息密度远高于前 30 个字符。
     *
     * <p><b>⚠️ 未传标题时由正文前 24 字派生</b>（见 {@code PostServiceImpl.normalizeTitle}）：
     * 老数据与第三方调用不会因为少一个字段就发不出帖，同时保证**任何列表都有标题可展示**。
     */
    private String title;

    /** 正文（1-2000 字） */
    private String content;

    /** 情绪标签 —— 见 {@code EmotionTag}（none/happy/anxious/...） */
    private String emotionTag;

    /** 帖子状态 —— 见 {@code PostStatus}（draft/pending/published/...） */
    private String status;

    /** 定时销毁时长（秒）；NULL = 永久不销毁 */
    private Integer ttlSeconds;

    /** 到期销毁时间 = created_at + ttl_seconds（定时任务扫描依据，走 idx_destroy 索引） */
    private LocalDateTime destroyAt;

    /** ⭐ 实际销毁时间（NULL=未销毁）—— <b>幂等判据</b>，条件更新的 WHERE 条件 */
    private LocalDateTime destroyedAt;

    /** 点赞数（冗余计数，靠数据库原子自增维护，不用"先查后写"） */
    private Integer likeCount;

    /** 评论数（冗余计数） */
    private Integer commentCount;

    /** 收藏数（冗余计数） */
    private Integer favoriteCount;

    /** 举报数（冗余计数，达阈值自动升级审核优先级） */
    private Integer reportCount;

    /** ⭐ IP 归属地（仅省级或"校内/校外"，<b>绝不落完整 IP</b>） */
    private String ipRegion;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /**
     * ⭐ 软删除时间（作者删除；NULL=未删除）。
     *
     * <p>{@code @TableLogic} 让 MyBatis-Plus 的查询自动追加 {@code deleted_at IS NULL}。
     * 注意配置里 {@code logic-delete-value} 写的是 {@code "NOW()"}，
     * 因此删除时会执行 {@code UPDATE ... SET deleted_at = NOW()}（写时间而非标志位）。
     */
    @TableLogic(value = "null", delval = "NOW()")
    private LocalDateTime deletedAt;
}
