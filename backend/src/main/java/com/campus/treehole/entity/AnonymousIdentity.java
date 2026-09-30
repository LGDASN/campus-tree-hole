package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 匿名身份 —— 对应表 {@code anonymous_identity}（见《数据库设计.md》第二章第 2 节）。
 *
 * <p><b>⭐⭐ 本实体是全项目最关键的一环：{@link #userId} 是唯一能把匿名内容还原到真人的字段。</b>
 *
 * <p>数据流是<b>两跳</b>结构：
 * <pre>
 *   post.anonymous_identity_id  ──第一跳──▶  anonymous_identity
 *                                              └─ user_id ──第二跳（受控）──▶  真人
 * </pre>
 * 正因如此，即使 {@code post} 表整个被拖库，攻击者也拿不到发帖人，
 * 必须再攻破本表。这就是"纵深防御"在本项目的具体落地。
 *
 * <p><b>⭐ 三条硬规则（只允许实现在 {@code AuthService.getOrCreateIdentity} 一处）</b>：
 * <ol>
 *   <li><b>贴内稳定</b> —— 同 {@code (post_id, user_id)} 恒返回同一 {@link #displayName}，
 *       靠唯一索引 {@code uk_post_user} 保证</li>
 *   <li><b>跨贴重随机</b> —— 不同 {@code post_id} 之间必须重新随机。
 *       <b>⚠️ 这条最容易漏</b>：若跨贴保持昵称，搜索昵称即可聚合一个人全部发言，等于实名</li>
 *   <li><b>贴内不撞名</b> —— 同一 {@code post_id} 内 {@link #displayName} 唯一，
 *       靠 {@code uk_post_name} 保证，冲突则重试</li>
 * </ol>
 *
 * <p><b>⚠️ 使用本实体时的两条禁令</b>：
 * <ul>
 *   <li>{@link #userId} <b>绝不允许出现在任何响应 DTO 中</b>（包括审核端）</li>
 *   <li><b>禁止把 {@code anonymousIdentityId → userId} 的映射写入 Redis 缓存</b>
 *       （E-05 隐私工程要求）—— 那等于把关键关联搬到另一个更容易被读取的地方</li>
 * </ul>
 */
@Data
@TableName("anonymous_identity")
public class AnonymousIdentity {

    @TableId(type = IdType.AUTO)
    private Long id;

    /**
     * ⭐ 真实用户 ID（逻辑外键 → user.id）。
     *
     * <p><b>接口层绝不暴露，仅服务端内部方法可读。</b>
     * 查询"我的树洞"时走两步查询（先按本字段查身份 ID，再按身份 ID 查帖子），
     * 刻意不写 JOIN —— 这样便于审计"谁访问了身份表"。
     */
    private Long userId;

    /** 该身份绑定的帖子 ID（楼主身份）；NULL = 尚未绑定（日抛身份用） */
    private Long postId;

    /** 展示用随机昵称，如"今晚的橘猫" —— 这是前台唯一可见的身份信息 */
    private String displayName;

    /** 匿名头像生成种子（前端据此本地生成几何图形，不使用用户上传图） */
    private String avatarSeed;

    /** 身份作用域：post 贴抛 / daily 日抛 —— 见 {@code IdentityScope} */
    private String scope;

    /** 日抛身份失效时间（当日 23:59:59；贴抛为 NULL） */
    private LocalDateTime expireAt;

    private LocalDateTime createdAt;
}
