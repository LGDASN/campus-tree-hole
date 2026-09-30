package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.User;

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
}
