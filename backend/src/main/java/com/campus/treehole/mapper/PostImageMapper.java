package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.PostImage;

/**
 * 帖子图片 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⚠️ 写入前必须确认 {@code exifStripped == true}</b>。
 * {@code exifStripped=0} 的图表示 EXIF 剥离失败（可能残留 GPS 坐标），
 * <b>不得进入发布流程</b> —— 宁可用不了图，也不能让带定位的图流出。
 *
 * <p>查询时按 {@code post_id} 批量查全部图片（一次查完，避免列表页 N+1 查询）。
 */
public interface PostImageMapper extends BaseMapper<PostImage> {
}
