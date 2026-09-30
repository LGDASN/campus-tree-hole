package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AnonymousIdentity;

/**
 * 匿名身份 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 本 Mapper 是全项目访问最敏感数据的地方，使用前请读三条约束</b>：
 *
 * <ol>
 *   <li><b>查询结果不得直接返回给接口层</b> —— {@code userId} 字段绝不允许出现在任何响应 DTO 中
 *       （包括审核端与个人中心）。需要展示身份时只取 {@code id + displayName + avatarSeed}。</li>
 *   <li><b>禁止把 {@code id → userId} 的映射写入 Redis</b>（E-05）——
 *       那等于把匿名隔离的关键关联搬到另一个更容易被读取的地方。</li>
 *   <li><b>"我的树洞"用两步查询</b>：先按 {@code userId} 查身份 ID 列表，
 *       再按身份 ID 查帖子。<b>刻意不写 JOIN</b>，这样便于审计"谁访问了身份表"。</li>
 * </ol>
 *
 * <p><b>⭐ 三条硬规则的落点</b>（唯一实现在 {@code AuthService.getOrCreateIdentity}）：
 * 贴内稳定（{@code uk_post_user}）、跨贴重随机、贴内不撞名（{@code uk_post_name}）。
 * 其中"贴内不撞名"需要<b>捕获唯一索引冲突后重试</b>，本 Mapper 的 {@code insert}
 * 会抛出 {@code DuplicateKeyException}，由 Service 层捕获重试（最多 5 次）。
 */
public interface AnonymousIdentityMapper extends BaseMapper<AnonymousIdentity> {
}
