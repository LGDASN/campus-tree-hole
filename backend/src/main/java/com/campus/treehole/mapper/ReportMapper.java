package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.Report;

/**
 * 举报 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 防重复举报靠唯一索引，不靠"先查后插"</b>
 * （{@code uk_reporter_target(reporter_id, target_type, target_id)}）：
 * <pre>{@code
 * try {
 *     reportMapper.insert(report);
 * } catch (DuplicateKeyException e) {
 *     throw new BizException(ErrorCode.DUPLICATE_OPERATION, "你已举报过该内容");
 * }
 * }</pre>
 * 若写成"先 SELECT 查有没有举报过，没有就 INSERT"，两个请求同时到达时
 * 都会通过检查，产生两条举报记录 —— 这是并发下必然出现的重复。
 *
 * <p><b>⭐ 举报合并到审核任务的正确写法</b>：新举报进来时
 * <b>插入 {@code audit_task} 并让 {@code uk_target_source} 冲突</b>，
 * 捕获后只把 {@code post.report_count + 1}，<b>不新建第二个任务</b>。
 * 5 人举报同一帖子应只产生 1 个任务 + 计数 5（T-REPORT-002）。
 *
 * <p><b>⚠️ 查询本表时必须注意 {@code reporterId} 是敏感字段</b>：
 * 出参 DTO 里不得包含它 —— 举报人一旦可能被识别，就没人敢举报了。
 */
public interface ReportMapper extends BaseMapper<Report> {
}
