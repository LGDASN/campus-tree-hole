package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.UploadRecord;

/**
 * 图片上传记录 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p>用于发帖时的<b>图片归属校验</b>与元数据补全（见 {@code UploadRecord} 的说明），
 * 以及孤儿文件清理任务。
 */
public interface UploadRecordMapper extends BaseMapper<UploadRecord> {
}
