package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AiReply;

/**
 * AI 暖心回复 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}，CRUD 免写 SQL。
 *
 * <p>无需 {@code @Mapper} 注解：启动类 {@code TreeHoleApplication} 已用
 * {@code @MapperScan("com.campus.treehole.mapper")} 统一扫描。
 */
public interface AiReplyMapper extends BaseMapper<AiReply> {
}
