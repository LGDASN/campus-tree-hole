package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

/**
 * 新增 / 修改敏感词的响应 —— 对应 {@code POST /words}（3.9.2）与 {@code PUT /words/{id}}（3.9.3）。
 *
 * <hr>
 *
 * <h2>⭐ 为什么要把「重建结果」返回给管理员</h2>
 *
 * <p>词条入库后系统会<b>重建 AC 自动机</b>（{@code WordFilterService.reload()}）。
 * 管理员最关心的是「<b>我加的这个词现在生效了吗</b>」，而这个问题的答案
 * 与"数据存进库了没有"是<b>两件独立的事</b>。
 *
 * <p>因此响应里必须区分：
 * <ul>
 *   <li>{@link #reloaded} —— 内存中的词库是否已切换成新版本（<b>是否真的生效</b>）</li>
 *   <li>{@link #reloadCostMs} —— 重建耗时，用于评估词库规模对热更新的影响</li>
 * </ul>
 *
 * <hr>
 *
 * <h2>⭐⭐ 重建失败时仍然返回 {@code code=0}（一个刻意的取舍）</h2>
 *
 * <p>文档明确要求：「<b>如果重建失败，接口应返回 {@code code=0} 但 {@code reloaded=false}</b>——
 * 词条已入库（下次重试会带上），不该因为重建失败而回滚数据。」
 *
 * <p>理由很实在：<b>数据写入是成功的</b>。若因为"内存刷新失败"而回滚数据库，
 * 管理员会以为"保存失败"从而反复重试，最终仍要靠定时任务（每 60 秒比对版本号）
 * 才能让词库一致 —— <b>回滚只会让数据和管理员的心智都更乱</b>。
 *
 * <p>正确做法是<b>如实返回"已保存但未生效"</b>，让管理员知道
 * 「数据没问题，稍后会自动生效，或可手动重试」。
 */
@Data
public class WordSaveResponse implements OperationLogAspect.Snapshotable {

    /** 词条 ID（新增时由数据库生成；修改时即路径参数的那个 ID） */
    private Long wordId;

    /**
     * 词库是否已成功重建并原子替换。
     *
     * <p>{@code false} 表示<b>数据已入库但内存词库未刷新</b>：
     * 定时任务（每 60 秒比对版本号）最终会把它带上，
     * 期间的检测仍使用旧词库。
     */
    private Boolean reloaded;

    /**
     * 重建耗时（毫秒）。{@code reloaded = false} 时为 {@code null}。
     *
     * <p><b>⭐ 为什么值得暴露</b>：它直接反映"词库规模 → 热更新代价"的关系。
     * 词库上千条时若重建超过秒级，就说明需要优化（分区重建 / 增量更新），
     * 而这个判断必须有数字支撑，不能靠感觉。
     */
    private Long reloadCostMs;

    /**
     * 变更后快照 —— <b>只含变更标识，不含词条正文以外的任何敏感信息</b>。
     *
     * <p><b>⚠️ 为什么快照里不放 {@code word} 字段的完整内容</b>：
     * {@code operation_log} 是长期留存的审计表，而<b>真实敏感词本身就是需要保护的数据</b>——
     * 把词库原文抄进审计日志，等于让任何有日志读取权限的人拿到词表。
     * 审计只需要回答"改的是哪一条、改成了什么档位"，因此用 ID + 档位即可。
     */
    @Override
    public String toSnapshotJson() {
        return "{\"id\":" + wordId
                + ",\"reloaded\":" + (reloaded != null && reloaded)
                + "}";
    }

    /** 目标 ID —— 让审计日志的 {@code target_id} 指向被改动的词条 */
    @Override
    public Long toTargetId() {
        return wordId;
    }
}
