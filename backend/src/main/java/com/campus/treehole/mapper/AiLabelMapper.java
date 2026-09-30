package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AiLabel;

/**
 * AI 内容识别结果 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 写入方式：识别完成后 {@code insert}，重复识别靠 {@code uk_target} 覆盖</b>。
 * 唯一索引 {@code uk_target(target_type, target_id)} 保证一条内容只保留一条最新结果。
 * 因此重试逻辑可以直接"先删再插"或捕获冲突后更新，不必担心堆积多条。
 *
 * <p><b>⚠️ AI 识别是异步的，写入失败不应影响主链路</b>：
 * {@code AiAuditAsyncService} 里必须 try-catch 全部异常并记 warn ——
 * 识别结果只是"辅助增强"，丢一条不影响发帖成功。
 *
 * <p><b>⚠️ 查询本表用于管理端展示时，出参不得包含 {@code userId}</b>
 * （本表本身没有该字段，但若 JOIN 帖子表取作者要格外小心）。
 */
public interface AiLabelMapper extends BaseMapper<AiLabel> {
}
