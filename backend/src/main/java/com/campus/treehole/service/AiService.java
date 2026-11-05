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
}
