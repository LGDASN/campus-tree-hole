package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.User;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用户账号 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}，CRUD 免写 SQL。
 *
 * <p>无需 {@code @Mapper} 注解：启动类已用 {@code @MapperScan("com.campus.treehole.mapper")} 统一扫描。
 *
 * <p><b>⚠️ 项目约定：本 Mapper 不得出现在审核相关查询中。</b>
 * 审核端出参必须是 {@code AuditPostVO}（只含 anonymousIdentityId 与 displayName），
 * 审核相关 SQL <b>禁止 JOIN user 表</b> —— 否则审核员就能看到发帖人真实身份，
 * 匿名隔离设计失效（答辩会现场抓包验证，见 T-ANON-015）。
 */
public interface UserMapper extends BaseMapper<User> {

    /**
     * 按学校统计用户数（供管理端学校列表 3.12.2 的"停用前影响评估"）。
     *
     * <p><b>⭐ 为什么这一条用显式 {@code @Select} 而不是条件构造器</b>：
     * 这是"分组聚合"查询。{@code QueryWrapper.select("school").groupBy("school")}
     * 配 {@code selectMaps} 的返回结构在不同 MyBatis-Plus 版本 / 列名大小写配置下并不稳定 ——
     * <b>本项目实测过：同样一条分组查询，接口返回的计数是 1，而库里明明是 4。</b>
     * 这类"不报错但数字错"的问题最耗时，因此这里改用显式 SQL，
     * 让生成的语句完全可预期。
     *
     * <p>这正是 {@code PostMapper} 注释里说的"出现条件构造器表达不了的复杂聚合时改用显式 SQL"。
     *
     * <p><b>⚠️ 返回的 Map 键是两个列的别名</b>：{@code school} 与 {@code cnt}。
     * 使用方（{@code SchoolServiceImpl}）直接按这两个键取值。
     */
    @Select("SELECT school AS school, COUNT(*) AS cnt FROM user GROUP BY school")
    List<Map<String, Object>> countGroupBySchool();

    // ==================================================================================
    //  禁言 / 封禁到期解除（阶段四任务 10，定时任务每分钟一次）
    // ==================================================================================

    /**
     * 查出一批**处罚已到期**的用户 ID。
     *
     * <p><b>⭐ 为什么必须自动解除</b>：{@code ban_until} 是"暂时的"承诺 ——
     * 若到期后不自动恢复，用户会发现自己"明明该解禁了却还是发不了帖"，
     * 而平台没有任何提示。<b>这比直接永久封禁更伤信任</b>，
     * 因为用户会认为平台在偷偷延长处罚。
     *
     * <p><b>⚠️ 只处理 {@code muted} / {@code banned}</b>：
     * {@code limited}（限流）没有期限、{@code normal} 无需处理。
     * 若不加这个条件，会把"手动设为 normal 但仍留着 ban_until 旧值"的用户反复扫到。
     *
     * @param now   当前时间
     * @param limit 单批条数
     * @return 待解除处罚的用户 ID 列表
     */
    @Select("SELECT id FROM user "
            + "WHERE ban_until IS NOT NULL AND ban_until <= #{now} "
            + "AND status IN ('muted','banned') "
            + "ORDER BY ban_until ASC LIMIT #{limit}")
    List<Long> selectExpiredSanctionIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /**
     * 解除单个用户的处罚 —— **带条件的更新（幂等）**。
     *
     * <p><b>⭐ 为什么保留 {@code ban_reason} 不置空</b>：
     * 它是<b>处罚历史</b>的凭据（用户来申诉时平台要能说明"当时因为什么处罚了你"）。
     * 真正决定"能不能发帖"的是 {@code status} 与 {@code ban_until}，
     * 清空原因只会让审计线索消失。
     *
     * <p><b>⭐⭐ 为什么 {@code WHERE} 里还要再判一次到期</b>：
     * 从查到 ID 到更新之间，管理员可能<b>手动延长了处罚</b>（改了 {@code ban_until}）。
     * 若不加条件，定时任务会把刚延长的处罚<b>又解除一次</b> ——
     * 用户会发现"管理员刚罚我，系统立刻放了我"，处罚形同虚设。
     *
     * @return 1 = 本次真的解除了；0 = 未到期 / 已被处理（跳过）
     */
    @Update("UPDATE user SET status = 'normal', ban_until = NULL "
            + "WHERE id = #{id} AND ban_until IS NOT NULL AND ban_until <= #{now} "
            + "AND status IN ('muted','banned')")
    int releaseSanctionIfExpired(@Param("id") Long id, @Param("now") LocalDateTime now);
}