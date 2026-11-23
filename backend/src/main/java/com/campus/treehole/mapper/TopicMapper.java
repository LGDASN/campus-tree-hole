package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Topic;

/**
 * 话题 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p>话题的增删改查都是单表操作，配合条件构造器即可，无需手写 SQL
 * （统计"话题下有多少帖子"用的是 {@code PostMapper.countByEmotionTag}，因为那是聚合查询）。
 */
public interface TopicMapper extends BaseMapper<Topic> {
}
