package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Post;
import org.apache.ibatis.annotations.Select;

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
}
