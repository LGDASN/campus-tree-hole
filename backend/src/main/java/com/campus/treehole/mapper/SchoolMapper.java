package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.School;

/**
 * 学校白名单 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⚠️ 本 Mapper 不提供删除</b>：学校用 {@code enabled} 停用，**永不删除** ——
 * 历史 {@code user.school} / {@code post.school} 存的是名称字符串，
 * 删除学校会让这些数据指向一个不存在的学校，语义断裂且不可恢复。
 *
 * <p><b>统计类查询（userCount / postCount）不走本 Mapper</b>：
 * 它们要按 {@code user.school} / {@code post.school} 分组，
 * 属于各自表的聚合查询，由 {@code UserMapper} / {@code PostMapper} 完成
 * （见 {@code SchoolServiceImpl} 的说明）。
 */
public interface SchoolMapper extends BaseMapper<School> {
}
