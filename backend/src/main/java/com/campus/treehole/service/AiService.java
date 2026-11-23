package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.response.AiLabelResponse;

import java.math.BigDecimal;

/**
 * AI 识别结果查询与误判回流（《接口文档.md》3.10.1 / 3.10.2）。
 *
 * <hr>
 *
 * <h2>⭐ 这个模块存在的意义：让 AI 的误判"可被统计"</h2>
 *
 * <p>AI 识别必然有误判（正常内容被判为违规）。
 * <b>没有回流机制，误判就只是"用户抱怨一下"，无法变成改进依据。</b>
 * 有了它，至少能回答三个问题：
 * <ol>
 *   <li>误判率多高？</li>
 *   <li>集中在哪个标签？（例如总是把"难过"判成"自伤"）</li>
 *   <li>换了模型/改了 prompt 之后，是变好还是变差？</li>
 * </ol>
 *
 * <p><b>⚠️ 本项目不训练模型</b>（2 人团队 + 课程设计），标记只入库不做训练 ——
 * <b>但通道预留在这里</b>。这体现的是工程上的可迭代思维，而不是"AI 用完就完了"。
 *
 * <h2>⭐⭐ 零身份泄露</h2>
 *
 * <p>出参只含 {@code anonymousIdentityId}（贴抛身份）与昵称，<b>绝不含 {@code userId}</b>，
 * 与审核队列同一条纪律。
 */
public interface AiService {

    /**
     * 识别结果列表 —— {@code GET /ai/labels}（3.10.1）。
     *
     * @param minScore      风险分下界（0~1，可空）
     * @param maxScore      风险分上界（0~1，可空）
     * @param falsePositive 只看已标记误判的（{@code null} = 不过滤）
     * @param cursor        游标（上一页最后一条 {@code labelId}），首页传 {@code null}
     * @param size          每页条数，默认 20、最大 100
     * @return 游标分页的识别结果列表
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 分数越界 / 区间颠倒 / {@code size}、{@code cursor} 非法
     */
    CursorResult<AiLabelResponse> listLabels(BigDecimal minScore, BigDecimal maxScore,
                                             Boolean falsePositive, Long cursor, Integer size);

    /**
     * 标记 / 取消标记误判 —— {@code PUT /ai/labels/{id}/false-positive}（3.10.2）。
     *
     * <p><b>⭐ 幂等</b>：把已标记的再标一次、把未标记的取消一次，都应成功而不是报错 ——
     * 审核员可能在列表上重复点击，<b>重复点击报错会让人以为操作失败了</b>。
     *
     * @param labelId       识别记录 ID
     * @param falsePositive {@code true} 标记 / {@code false} 取消
     * @throws com.campus.treehole.common.exception.BizException {@code 10004} 记录不存在
     */
    void markFalsePositive(Long labelId, boolean falsePositive);
    /**
     * 查询 AI 运行时配置 —— {@code GET /ai/config}（3.10.3）。
     *
     * <p><b>⭐⭐⭐ 返回体不含 {@code apiKey}</b>（连脱敏形式都没有），
     * 只给 {@code apiKeyConfigured} 布尔值。理由见 {@code AiConfigResponse} 类注释。
     *
     * @return 当前配置
     */
    com.campus.treehole.dto.response.AiConfigResponse getConfig();

    /**
     * 修改 AI 配置 —— {@code PUT /ai/config}（3.10.4）。
     *
     * <p><b>⭐⭐ 部分更新语义</b>：未传的字段保持不变。
     * 若做成"全量覆盖"，前端只想关开关却漏传阈值时，<b>阈值会被重置</b> ——
     * 而阈值直接决定"多少内容转人工"，这种意外非常危险。
     *
     * <p><b>⭐⭐ 必须可追溯</b>（文档要求 {@code EDIT_AI_CONFIG} 含前后快照）：
     * 阈值改错会导致<b>审核量爆炸或违规内容漏放</b>，
     * 因此返回 {@code before/after} 供审计切面写快照（见 {@code AiConfigUpdateResponse}）。
     *
     * <p><b>⭐ 改完立即生效</b>：配置是内存单例（{@code AiProperties}），
     * 下一次 AI 调用就读到新值 —— <b>不需要"热更新"机制</b>，因为这个读取频率低、代价可忽略。
     *
     * @param request 变更项（全部可选）
     * @return 修改前后两份配置
     */
    com.campus.treehole.dto.response.AiConfigUpdateResponse updateConfig(
            com.campus.treehole.dto.request.AiConfigRequest request);

    /**
     * 恢复为启动时的默认 AI 配置 —— {@code POST /ai/config/reset}。
     *
     * <p>默认值来自 {@code application.yml / application-local.yml} 的启动快照，
     * 不是代码里另写一份常量。<b>改错阈值后的"后悔药"必须是真的</b>，
     * 否则管理员只能靠记忆逐项改回去。
     */
    com.campus.treehole.dto.response.AiConfigUpdateResponse resetConfig();

    /**
     * AI 运行统计 —— {@code GET /ai/config/stats}。
     *
     * <p>识别总量、今日量、转人工量、误判率、平均风险分、回复量，
     * 全部由数据库实时聚合（{@code ai_label} / {@code ai_reply}）。
     */
    com.campus.treehole.dto.response.AiConfigStatsResponse getConfigStats();

    /**
     * AI 连通性自检 —— {@code POST /ai/config/test}。
     *
     * <p><b>真实发起一次极小的模型调用</b>并测量往返耗时；
     * 未配置 Key / 网络不通 / 额度耗尽都如实返回失败原因，绝不假装成功。
     */
    com.campus.treehole.dto.response.AiConfigTestResponse testConnection();

    /**
     * 内容识别试跑 —— {@code POST /ai/test-audit}。
     *
     * <p>用当前配置对一段文本做识别，返回风险分、标签、情绪，
     * 以及"是否达到人工阈值 / 自动处置阈值"——让管理员在改阈值前先看到效果。
     *
     * @param text 待检文本（1~2000 字）
     * @throws com.campus.treehole.common.exception.BizException {@code 10001} 文本为空或超长
     */
    com.campus.treehole.dto.response.AiAuditTestResponse testAudit(String text);
}