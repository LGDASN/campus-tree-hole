package com.campus.treehole.service;

import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.dto.request.WordSaveRequest;
import com.campus.treehole.dto.response.WordResponse;
import com.campus.treehole.dto.response.WordSaveResponse;
import com.campus.treehole.dto.response.WordTestResponse;

/**
 * 敏感词库管理服务（《接口文档.md》3.9.1~3.9.4）。
 *
 * <p><b>⭐⭐ 本服务是"词库的唯一写入口"</b>：
 * {@code sensitive_word} 表的增删改只允许经这里，
 * 因为<b>每次写操作都必须触发一次 {@code WordFilterService.reload()}</b> ——
 * 只改库不重建自动机，等于"后台显示已修改、实际检测仍是旧的"，
 * 而这种不一致<b>从界面上完全看不出来</b>。
 *
 * <p>（读取侧则另有约定：只有 {@code WordFilterServiceImpl} 可以直接查词库构建自动机，
 * 见 {@code WordFilterSingleEntryTest} 的规则①。本服务的写操作会登记在
 * 该测试的白名单里 —— 因为它确实需要读写词库，理由见实现类注释。）
 */
public interface WordService {

    /**
     * 词库分页查询 —— {@code GET /words}（3.9.1）。
     *
     * <p><b>⭐ 为什么本接口用 {@code page}/{@code size} 而不是游标分页</b>
     * （文档 3.9.1 的说明）：管理端需要「跳到第 5 页」「共 128 条」这类信息
     * 来逐条核对词库；且词库变动频率低，不会有信息流的「翻页跳动」问题。
     * <b>分页方式应按场景选，不要全站一刀切。</b>
     *
     * @param keyword  词条关键词（模糊匹配，可空）
     * @param category 分类筛选（可空）
     * @param action   命中动作筛选（可空）
     * @param enabled  启用状态筛选（可空；注意 {@code null} 与 {@code false} 不同）
     * @param page     页码（从 1 起，默认 1）
     * @param size     每页条数（默认 20，最大 100）
     * @return 分页结果
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 页码/页大小非法，或 {@code category}/{@code action} 取值非法
     */
    PageResult<WordResponse> listWords(String keyword, String category, String action,
                                       Boolean enabled, Integer page, Integer size);

    /**
     * 新增词条 —— {@code POST /words}（3.9.2）。
     *
     * <p><b>⭐⭐ 正则必须先试编译</b>：{@code matchType = regex} 时先
     * {@code Pattern.compile()}，失败返回 {@code 10001}。
     * 非法正则会<b>让整个词库加载失败、全站检测瘫痪</b> —— 一个错误词条能废掉整套治理能力。
     *
     * <p><b>⭐ 同分类下词条不可重复</b>（唯一索引 {@code uk_word_category}）：
     * 命中时返回 {@code 20004}。
     *
     * @param request 词条内容
     * @return 词条 ID + 重建结果
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 正则非法 / 分类或动作取值非法 /
     *         {@code 20004} 同分类下词条已存在
     */
    WordSaveResponse createWord(WordSaveRequest request);

    /**
     * 修改词条 —— {@code PUT /words/{id}}（3.9.3）。
     *
     * <p><b>⭐ 部分更新语义</b>：{@code null} 表示不修改该字段。
     *
     * <p><b>⭐⭐ 文档的一条运营原则（值得保留在代码里）</b>：
     * 「修改比删除安全 —— <b>误伤时优先『降级动作』而不是删词</b>」。
     * 例如某词原本 {@code action=intercept} 导致正常内容被拦，
     * 应改为 {@code action=log}（只记录不拦截）观察一段时间再决定；
     * <b>直接删词会让这个词再次畅通无阻地被使用</b>。
     *
     * @param id      词条 ID
     * @param request 要修改的字段（null = 不改）
     * @return 词条 ID + 重建结果
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 词条不存在 ·
     *         {@code 10001} 正则非法 / 取值非法 ·
     *         {@code 20004} 改后与同分类其他词条重复
     */
    WordSaveResponse updateWord(Long id, WordSaveRequest request);

    /**
     * 删除词条 —— {@code DELETE /words/{id}}（3.9.4）。
     *
     * <p><b>⭐⭐ 物理删除而非软删除</b>（文档 3.9.4 的说明）：
     * 词库不是用户数据，无需留痕（变更本身已在 {@code operation_log} 有记录）。
     * 留着 {@code enabled=0} 的僵尸词条会让词库越来越难维护。
     *
     * @param id 词条 ID
     * @return 重建结果
     * @throws com.campus.treehole.common.exception.BizException {@code 10004} 词条不存在
     */
    WordSaveResponse deleteWord(Long id);

    /**
     * 词条匹配测试 —— {@code POST /words/test}（3.9.5）。
     *
     * <p><b>⭐⭐ 本接口只读：不落库、不影响 {@code hitCount}</b>（文档明确要求）。
     * 「测试」不该污染统计 —— 否则一个反复调试的管理员会把某词的命中数刷到很高，
     * 让"命中次数"这个优化依据失真。
     *
     * <p><b>⭐ 必须返回 {@code normalizedText}</b>：变体归一化会改写文本，
     * 管理员只有看到归一化结果才能理解"为什么这个词被命中了"。
     *
     * <p><b>⚠️ 实现上必须走 {@code WordFilterService.test()}，
     * 不许自己拼一套检测</b> —— 否则测出来的结果与线上真实判定不一致，
     * 那这个调试工具<b>反而会误导人</b>。
     *
     * @param text 待测试文本（1~2000 字）
     * @return 归一化文本、命中明细、最终动作、耗时、词库版本
     * @throws com.campus.treehole.common.exception.BizException {@code 10001} 文本为空或超长
     */
    WordTestResponse testWord(String text);
}
