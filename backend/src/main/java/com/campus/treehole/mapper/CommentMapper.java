package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Comment;

/**
 * 评论 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 二级评论的查询方式</b>：一次查出该帖全部评论，在 Service 层按
 * {@code parentId} 组装成两级树 —— 不要用递归查库（N+1 问题）。
 * 每个父评论只返回最近 3 条回复，其余前端点"展开更多"再取。
 *
 * <p><b>⚠️ 层级校验必须在写库前完成</b>：插入二级评论前要先查父评论，
 * 确认其 {@code parentId} 为 NULL（即父评论必须是一级评论），
 * <b>不能只信前端传参</b> —— 否则可以构造请求把评论挂到二级评论下，形成无限嵌套。
 */
public interface CommentMapper extends BaseMapper<Comment> {
}
