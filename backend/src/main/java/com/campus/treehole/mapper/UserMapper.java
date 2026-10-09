package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.User;
import org.apache.ibatis.annotations.Select;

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
}
