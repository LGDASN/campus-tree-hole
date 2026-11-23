package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.AiLabel;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.math.BigDecimal;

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

    /**
     * 写入或覆盖一条识别结果（{@code INSERT ... ON DUPLICATE KEY UPDATE}）。
     *
     * <p><b>⭐⭐ 为什么必须是 upsert，而不是"先查再 insert/update"</b>：
     * 这是<b>异步线程</b>在写库，同一内容可能被并发识别两次
     * （帖子被编辑后重新识别、或人工重跑）。若用"先查后插"，
     * 两个线程都可能查到"不存在"然后都去插 —— 后一个撞 {@code uk_target} 抛异常，
     * 而<b>那是异步线程里，异常只会变成一行日志</b>，
     * 表现为"某些帖子永远拿不到新的识别结果"。
     * <b>交给数据库一条语句保证原子性，比在 Java 里判存在性可靠。</b>
     *
     * <p><b>⭐ 为什么要重置 {@code is_false_positive = 0}</b>：
     * 该字段是"管理员对<b>这一次识别结果</b>的否定"。
     * 内容被编辑后重新识别，得到的是<b>新结论</b>，旧的否定自然失效 ——
     * 保留它会让管理端显示"已标记误判"，但那是对旧内容的判断，会误导人。
     *
     * <p><b>⚠️ {@code emotion_source} 固定写 {@code 'ai'}</b>：
     * 用户手选的情绪在 {@code post.emotion_tag}，本表这条是 AI 推断的，两者不能混。
     *
     * @param targetType   post / comment
     * @param targetId     内容 ID
     * @param provider     服务商标识（如 deepseek）
     * @param riskScore    风险分 0~1
     * @param labelsJson   命中标签 JSON（如 {@code [{"label":"abuse"}]}）
     * @param emotionGuess AI 推断的情绪（可为 null）
     * @return 受影响行数（1 = 新增，2 = 覆盖）
     */
    @Insert("INSERT INTO ai_label (target_type, target_id, provider, risk_score, labels, "
            + "emotion_guess, emotion_source, is_false_positive) "
            + "VALUES (#{targetType}, #{targetId}, #{provider}, #{riskScore}, #{labelsJson}, "
            + "#{emotionGuess}, 'ai', 0) "
            + "ON DUPLICATE KEY UPDATE provider = VALUES(provider), "
            + "risk_score = VALUES(risk_score), labels = VALUES(labels), "
            + "emotion_guess = VALUES(emotion_guess), emotion_source = 'ai', "
            + "is_false_positive = 0, created_at = NOW(3)")
    int upsert(@Param("targetType") String targetType,
               @Param("targetId") Long targetId,
               @Param("provider") String provider,
               @Param("riskScore") BigDecimal riskScore,
               @Param("labelsJson") String labelsJson,
               @Param("emotionGuess") String emotionGuess);

    /**
     * 平均风险分 —— 供管理端 AI 配置页展示（{@code GET /ai/config/stats}）。
     *
     * <p><b>⭐ 用一条聚合查询而不是取全表到内存里算</b>：
     * {@code ai_label} 会随发帖量持续增长，把整表捞出来再求平均是典型的写法错误。
     * 表为空时返回 {@code null}，由调用方转成 0。
     */
    @Select("SELECT AVG(risk_score) FROM ai_label")
    BigDecimal avgRiskScore();
}
