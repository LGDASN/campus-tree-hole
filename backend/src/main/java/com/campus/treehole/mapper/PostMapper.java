package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Post;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 帖子 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 为什么本 Mapper 目前没有自定义方法、也没有对应 XML</b>
 *
 * <p>原计划在 {@code PostMapper.xml} 里写三类复杂 SQL，实现阶段发现
 * <b>MyBatis-Plus 的 {@code LambdaQueryWrapper} / {@code LambdaUpdateWrapper} 完全够用</b>，
 * 因此刻意不引入 XML —— 少维护一层文件，且条件构造是类型安全的（改字段名会编译报错，
 * 而 XML 里写错列名只会在运行时才发现）。三处对应写法如下：
 *
 * <p><b>① TTL 销毁的条件更新（幂等核心，T-TTL-004）</b>
 * <pre>{@code
 * LambdaUpdateWrapper<Post> w = new LambdaUpdateWrapper<Post>()
 *         .eq(Post::getId, id)
 *         .isNull(Post::getDestroyedAt)          // ⭐ 幂等判据
 *         .set(Post::getStatus, PostStatus.DESTROYED.getCode())
 *         .set(Post::getDestroyedAt, LocalDateTime.now());
 * int rows = postMapper.update(null, w);
 * // rows == 1 才表示"抢到销毁权"，据此决定是否继续删图片 / 隐藏评论
 * // rows == 0 说明已被其他线程销毁过，直接返回，不重复执行
 * }</pre>
 *
 * <p><b>② 首页四层过滤链（BR-022，顺序不可颠倒）</b>
 * <pre>{@code
 * LambdaQueryWrapper<Post> w = new LambdaQueryWrapper<Post>()
 *         .eq(Post::getSchool, school)                       // ① 校园围墙（必须最先，缩小数据范围）
 *         .eq(Post::getStatus, PostStatus.PUBLISHED.getCode()) // ③ 仅公开可见（排除 pending/blocked）
 *         .isNull(Post::getDestroyedAt)                      // ④ 未销毁
 *         .lt(cursor != null, Post::getId, cursor)           // 游标分页
 *         .orderByDesc(Post::getId)
 *         .last("LIMIT " + (size + 1));                      // 多取一条判断 hasMore
 * // ② 已屏蔽用户需 join 黑名单，见下方说明
 * }</pre>
 *
 * <p><b>③ 计数原子自增（不许"先查后写"）</b>
 * <pre>{@code
 * postMapper.update(null, new LambdaUpdateWrapper<Post>()
 *         .eq(Post::getId, postId)
 *         .setSql("like_count = like_count + 1"));    // ⭐ 交给数据库原子执行
 * }</pre>
 *
 * <p><b>⚠️ 什么时候才真的需要写 XML</b>：出现"多表 JOIN + 动态排序字段 + 复杂聚合"
 * 这类条件构造器表达不了的 SQL 时再建 XML。<b>建立时必须保留合法骨架</b>
 * （XML 声明 + DOCTYPE + {@code <mapper>} 根标签），空文件会导致启动失败。
 * <b>能用 {@code @Select} 注解解决的，就不必建 XML</b>（见下方 {@link #countGroupBySchool()}）。
 */
public interface PostMapper extends BaseMapper<Post> {

    /**
     * 按学校统计帖子数（供管理端学校列表 3.12.2 的"停用前影响评估"）。
     *
     * <p><b>⭐ 为什么用显式 {@code @Select} 而不是条件构造器</b>：
     * 与 {@code UserMapper.countGroupBySchool()} 同理 —— 分组聚合用
     * {@code QueryWrapper.select(...).groupBy(...)} 配 {@code selectMaps} 的返回结构
     * 在不同版本 / 列名大小写配置下并不稳定，本项目实测出现过"返回 1 而实际是 5"。
     * 显式 SQL 让语句完全可预期。
     *
     * <p><b>⭐ 这里必须显式写 {@code deleted_at IS NULL}</b>：
     * {@code @TableLogic} 的自动过滤<b>只对 MyBatis-Plus 生成的方法生效</b>，
     * 手写 {@code @Select} 的 SQL 不会被追加条件。
     * 若漏掉它，"学校帖子数"会把用户已删除的帖子也算进去，
     * 与 3.1.4 的 {@code postCount} 口径不一致。
     */
    @Select("SELECT school AS school, COUNT(*) AS cnt FROM post "
            + "WHERE deleted_at IS NULL GROUP BY school")
    List<Map<String, Object>> countGroupBySchool();

    /**
     * 某人**收到**的赞总数（自己所有帖子的 {@code like_count} 之和）—— 个人主页「获赞」。
     *
     * <p><b>⚠️ 为什么用子查询而不是 {@code post.user_id}</b>：{@code post} 表刻意不存
     * {@code user_id}，"我的帖子"只能经 {@code anonymous_identity} 反查。
     * 用子查询而非 JOIN，是让"身份表被访问"这件事在 SQL 里显式可见
     * （与 3.1.8 的两步查询同一思路）。
     *
     * <p><b>⚠️ 必须显式写 {@code deleted_at IS NULL}</b>：手写 {@code @Select}
     * 不会被 {@code @TableLogic} 追加条件。
     */
    @Select("SELECT COALESCE(SUM(p.like_count), 0) FROM post p "
            + "WHERE p.deleted_at IS NULL AND p.anonymous_identity_id IN "
            + "(SELECT ai.id FROM anonymous_identity ai WHERE ai.user_id = #{userId})")
    long sumLikeCountByOwner(@Param("userId") Long userId);

    /**
     * 统计某个学校在时间窗内**各情绪标签的帖子数**（首页右栏「热门话题」，3.4.8）。
     *
     * <p><b>⭐ 为什么是显式 {@code @Select} 而不是 {@code selectMaps(wrapper)}</b>：
     * 这里要的是 {@code GROUP BY + ORDER BY COUNT(*) DESC + LIMIT}，
     * 条件构造器写得出但可读性差；本项目对聚合查询统一用显式 SQL（与
     * {@link #countGroupBySchool()} 同一取舍）。
     *
     * <p><b>⚠️ 三个条件都不能省</b>：
     * <ul>
     *   <li>{@code deleted_at IS NULL} —— 手写 SQL 不会被 {@code @TableLogic} 自动追加</li>
     *   <li>{@code status = 'published'} —— 话题榜绝不能把待审/屏蔽内容算成"热门"</li>
     *   <li>{@code emotion_tag <> 'none'} —— "未标注"不是一个话题，见 3.4.8 的设计说明</li>
     * </ul>
     *
     * @param school 学校（围墙）
     * @param since  时间窗起点（含）
     * @param limit  取前 N 个
     * @return 每行 {@code tag} + {@code cnt}（列名与别名一致，便于内存映射）
     */
    /**
     * 某个情绪标签下**全部**（不限时间窗）的可见帖子数 —— 话题删除校验的依据。
     *
     * <p><b>⚠️ 为什么与榜单口径分开</b>：榜单是"最近 7 天"，而删除校验必须看全部 ——
     * 否则会出现"榜单显示 0 条，却因为有一条三个月前的帖子而删不掉"的费解情况。
     */
    @Select("SELECT COUNT(*) FROM post WHERE deleted_at IS NULL AND status = 'published' "
            + "AND destroyed_at IS NULL AND emotion_tag = #{tag}")
    long countByEmotionTag(@Param("tag") String tag);

    /**
     * 全平台（不限学校）各情绪标签在时间窗内的帖子数 —— 话题榜单用。
     *
     * <p>与 {@link #countEmotionTagInWindow} 的区别：后者限定学校（首页右栏按本校），
     * 前者用于管理端"话题活跃度"的整体视图。
     */
    @Select("SELECT emotion_tag AS tag, COUNT(*) AS cnt FROM post "
            + "WHERE status = 'published' AND deleted_at IS NULL AND destroyed_at IS NULL "
            + "AND emotion_tag <> 'none' AND created_at >= #{since} "
            + "GROUP BY emotion_tag")
    List<Map<String, Object>> countEmotionTagSince(@Param("since") LocalDateTime since);
    @Select("SELECT emotion_tag AS tag, COUNT(*) AS cnt FROM post "
            + "WHERE school = #{school} AND status = 'published' AND deleted_at IS NULL "
            + "AND destroyed_at IS NULL AND emotion_tag <> 'none' AND created_at >= #{since} "
            + "GROUP BY emotion_tag ORDER BY cnt DESC, emotion_tag ASC LIMIT #{limit}")
    List<Map<String, Object>> countEmotionTagInWindow(@Param("school") String school,
                                                     @Param("since") LocalDateTime since,
                                                     @Param("limit") int limit);

    /**
     * ⭐ 判断帖子**物理上**是否存在（**绕过 {@code @TableLogic} 的自动过滤**）。
     *
     * <p><b>⭐⭐ 为什么需要这个方法 —— 它是 {@code 10004} 与 {@code 20002} 能区分开的前提</b>
     *
     * <p>{@code @TableLogic} 会给所有 MyBatis-Plus 生成的查询自动追加
     * {@code deleted_at IS NULL}。因此 {@code selectById(id)} 对**已软删除**的帖子
     * 返回 {@code null} —— 与"这个 ID 从来没存在过"**完全无法区分**。
     *
     * <p>而《接口文档.md》3.4.3 要求这两者返回<b>不同的错误码</b>：
     * <ul>
     *   <li>{@code 10004}（帖子 ID 查无记录）—— 链接是错的 / 帖子从未存在</li>
     *   <li>{@code 20002}（已删除）—— <b>内容确实存在过，作者自己删的</b></li>
     * </ul>
     *
     * <p><b>为什么这个区分值得专门写一个方法</b>：用户点了一个旧链接，
     * 若一律回"内容不存在"，他会以为平台在偷偷删东西；
     * 回"内容已删除"才是事实。这与 3.4.5"已销毁返回 {@code 20002} 而不是 404"
     * 是同一个设计原则 —— <b>给出正确的语义，用户才不会觉得平台不可信。</b>
     *
     * <p><b>⚠️ 本方法刻意不做任何业务过滤</b>：它只回答"这一行在不在"。
     * 业务上的"能不能操作"（状态、归属、TTL）都由 Service 判断 ——
     * 把判断混进这个方法会让它变得不可复用。
     *
     * @return 1 = 物理存在（可能已软删除）；0 = 从未存在
     */
    @Select("SELECT COUNT(*) FROM post WHERE id = #{id}")
    int existsIgnoringLogicDelete(@Param("id") Long id);

    /**
     * ⭐ 软删除帖子（**绕过 {@code @TableLogic}，同时置 {@code status = 'deleted'}**）。
     *
     * <p><b>⭐⭐ 为什么不直接用 {@code deleteById}（MyBatis-Plus 生成的方法）</b>：
     * {@code deleteById} 只做一件事 —— 生成
     * {@code UPDATE post SET deleted_at = NOW() WHERE id = ? AND deleted_at IS NULL}。
     * 它<b>不会改 {@code status} 列</b>，结果是：
     * <pre>
     *   status = 'published'   ← 说"已发布"
     *   deleted_at = 2026-10-11 15:30:00   ← 说"已删除"
     * </pre>
     * <b>同一行里两个字段互相矛盾</b>。虽然 {@code @TableLogic} 能挡住查询，
     * 但任何直接读这张表的东西（DBA 排查、数据导出、将来某个忘了加过滤条件的统计 SQL）
     * 都会看到这条"已发布的帖子"。
     *
     * <p>本方法把状态列一起改掉，让**每一行自身就是自洽的**。
     * 这与 TTL 销毁的做法一致（那里也是同时置 {@code status='destroyed'} 与 {@code destroyed_at}）。
     *
     * <p><b>⚠️ {@code AND deleted_at IS NULL} 是幂等护栏</b>：
     * 重复调用时影响行数为 0，Service 据此判断"是否是我删的"，
     * 避免并发重复删除时两边都以为成功、并各自去级联删评论。
     *
     * @return 受影响行数：1 = 本次删除成功；0 = 已被删除过（或不存在）
     */
    @Update("UPDATE post SET status = 'deleted', deleted_at = NOW() "
            + "WHERE id = #{id} AND deleted_at IS NULL")
    int softDeleteById(@Param("id") Long id);

    // ==================================================================================
    //  TTL 销毁扫描（阶段四任务 10，定时任务每分钟一次）
    // ==================================================================================

    /**
     * 查出一批**已到期待销毁**的帖子 ID（TTL 销毁扫描的第一步）。
     *
     * <p><b>⭐⭐ {@code status NOT IN ('pending','blocked')} 这个条件不能漏</b>（BR-061）：
     * 审核中与已屏蔽的帖子是<b>审核证据</b> —— 若因 TTL 到期被删掉，
     * 会导致「违规内容消失、举报无法处理、用户申诉时平台拿不出依据」。
     * <b>审核结论确定后</b>才会重新计算 {@code destroy_at}（见 3.8.3）。
     *
     * <p><b>⚠️ 必须显式写 {@code deleted_at IS NULL}</b>：
     * 手写 SQL <b>不会</b>被 MyBatis-Plus 的 {@code @TableLogic} 自动追加条件
     * （这条铁律本项目已多次踩到）。漏了它会把"用户已删除的帖子"也算进来，
     * 虽然结果无害，但会让扫描日志里的数量失真、干扰排查。
     *
     * <p><b>⭐ 为什么先查 ID 再逐条条件更新，而不是一条大 UPDATE</b>：
     * <ol>
     *   <li>一条 {@code UPDATE ... WHERE destroy_at <= NOW()} 会锁住大量行，
     *       长事务会拖慢发帖与信息流查询</li>
     *   <li>逐条更新能<b>精确记录销毁了哪些帖子</b>，便于日志与测试断言</li>
     *   <li>配合 {@code LIMIT} 可以控制单轮负载，避免积压时一次冲垮数据库</li>
     * </ol>
     *
     * @param now   当前时间（由调用方传入，便于测试注入"未来时间"）
     * @param limit 单批条数
     * @return 待销毁帖子 ID 列表
     */
    @Select("SELECT id FROM post "
            + "WHERE destroy_at IS NOT NULL AND destroy_at <= #{now} AND destroyed_at IS NULL "
            + "AND status NOT IN ('pending','blocked') AND deleted_at IS NULL "
            + "ORDER BY destroy_at ASC LIMIT #{limit}")
    List<Long> selectExpiredDestroyIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * 销毁单个帖子 —— **带条件的更新（幂等）**。
     *
     * <p><b>⭐⭐ 为什么更新语句里要重复一遍筛选条件</b>：
     * 从"查到 ID"到"执行更新"之间有一小段时间窗口，期间帖子可能：
     * <ul>
     *   <li>已被审核员处置为 {@code blocked}（变成审核证据，不该销毁）</li>
     *   <li>已被作者删除</li>
     *   <li>已被上一轮扫描或另一个实例销毁</li>
     * </ul>
     * 把这些条件写进 {@code WHERE}，<b>受影响行数为 0 就说明"不该销毁"或"已经销毁"</b>，
     * 两种情况下跳过都是正确行为。**这就是"条件更新（5.2①）"在定时任务里的应用。**
     *
     * <p>⚠️ {@code destroyed_at = NOW(3)} 是<b>销毁事实</b>，只写一次；
     * {@code destroy_at} 保留，便于事后追查"它本该什么时候被销毁"。
     *
     * @return 1 = 本次真的销毁了；0 = 已被销毁 / 状态已变 / 未到期（跳过）
     */
    @Update("UPDATE post SET status = 'destroyed', destroyed_at = NOW(3) "
            + "WHERE id = #{id} AND destroy_at IS NOT NULL AND destroy_at <= #{now} "
            + "AND destroyed_at IS NULL AND status NOT IN ('pending','blocked') "
            + "AND deleted_at IS NULL")
    int destroyIfExpired(@Param("id") Long id, @Param("now") LocalDateTime now);
    // ==================================================================================
    //  管理端统计（3.11.1 用户列表）—— 批量，避免 N+1
    // ==================================================================================

    /**
     * 批量统计一批用户的**发帖数**。
     *
     * <p><b>⭐⭐ 为什么要 JOIN {@code anonymous_identity}</b>：
     * {@code post} 表<b>没有 userId</b>（匿名隔离的设计要求）——
     * 用户与其帖子的唯一联系是
     * {@code post.anonymous_identity_id → anonymous_identity.user_id}。
     * <b>这是匿名模型带来的必然代价：任何"按用户统计"都要走这一跳。</b>
     *
     * <p><b>⚠️ 必须显式写 {@code p.deleted_at IS NULL}</b>：
     * 手写 SQL <b>不会</b>被 {@code @TableLogic} 自动追加条件 ——
     * 漏了它会把用户已删除的帖子也算进发帖数。
     *
     * <p><b>⚠️ 这里 JOIN 的是 {@code anonymous_identity} 而<b>不是</b> {@code user}</b>：
     * 统计只需要 {@code user_id} 这个数字，不需要用户资料。
     *
     * @param userIds 用户 ID 列表（调用方保证非空）
     * @return 每行 {@code {ownerId, cnt}}；没有帖子的用户不会出现在结果里
     */
    @Select("<script>"
            + "SELECT ai.user_id AS ownerId, COUNT(*) AS cnt "
            + "FROM post p "
            + "JOIN anonymous_identity ai ON ai.id = p.anonymous_identity_id "
            + "WHERE p.deleted_at IS NULL AND ai.user_id IN "
            + "<foreach collection='userIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY ai.user_id"
            + "</script>")
    List<Map<String, Object>> countByOwnerIds(@Param("userIds") List<Long> userIds);

    /**
     * 批量统计一批用户的**累计违规次数**（被处置过的审核任务数）。
     *
     * <p><b>⭐ 口径与审核端 {@code previousViolations} 完全一致</b>：
     * 只统计 {@code status='done'} 且结果为 {@code limit/block/ban} 的任务 ——
     * <b>{@code pass} 不计入</b>（否则被误判后平反的内容也会算成前科，
     * 管理员据此加重处置就冤枉人了）。
     *
     * <p><b>⚠️ ON 条件里的 {@code t.target_type = 'post'} 不能漏</b>：
     * 评论任务的 {@code target_id} 是<b>评论 ID</b>，拿它去 JOIN {@code post.id}
     * 会关联到完全无关的帖子，<b>统计出离谱的数字且不报错</b>。
     *
     * @param userIds 用户 ID 列表（调用方保证非空）
     * @return 每行 {@code {ownerId, cnt}}
     */
    @Select("<script>"
            + "SELECT ai.user_id AS ownerId, COUNT(*) AS cnt "
            + "FROM audit_task t "
            + "JOIN post p ON p.id = t.target_id AND t.target_type = 'post' "
            + "JOIN anonymous_identity ai ON ai.id = p.anonymous_identity_id "
            + "WHERE t.status = 'done' AND t.result IN ('limit','block','ban') "
            + "AND p.deleted_at IS NULL AND ai.user_id IN "
            + "<foreach collection='userIds' item='id' open='(' separator=',' close=')'>#{id}</foreach> "
            + "GROUP BY ai.user_id"
            + "</script>")
    List<Map<String, Object>> countViolationsByOwnerIds(@Param("userIds") List<Long> userIds);
}