package com.campus.treehole.controller;

import com.campus.treehole.common.annotation.LogOperation;
import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.dto.request.WordTestRequest;
import com.campus.treehole.dto.response.WordTestResponse;
import com.campus.treehole.dto.request.WordSaveRequest;
import com.campus.treehole.dto.response.WordResponse;
import com.campus.treehole.dto.response.WordSaveResponse;
import com.campus.treehole.security.annotation.RequireAdmin;
import com.campus.treehole.service.WordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 敏感词库管理接口（《接口文档.md》3.9.1~3.9.4）。
 *
 * <p><b>⭐⭐ 类级 {@code @RequireAdmin}</b>：整个词库管理只对管理员开放。
 * 词库是<b>全局治理配置</b>——谁能改词库，谁就能决定"什么内容会被拦、什么会被放行"，
 * 这是<b>最高的内容治理权限</b>，不该开放给审核员（审核员只处置具体内容，不制定规则）。
 *
 * <p><b>⚠️ 本类不写类级 {@code @RequestMapping}</b>：与 {@code CommentController} 同理，
 * 方法路径直接写全，避免"类级前缀强制拼接"导致契约路径不一致。
 *
 * <hr>
 *
 * <h2>⭐ 所有写操作都记 {@code EDIT_WORD}</h2>
 *
 * <p>{@code operation_log.action} 的建表注释里已预定义 {@code EDIT_WORD}。
 *
 * <p><b>{@code reason} 取自请求体的 {@code remark}</b>——
 * 这正是把 {@code remark} 收紧为必填的原因（见 {@code WordSaveRequest} 的类注释）：
 * {@code operation_log.reason} 是 {@code NOT NULL}，
 * 若 {@code remark} 为空，切面会拿不到理由、<b>日志插入失败并被静默吞掉</b>，
 * 表现为"这次变更没有审计记录"，而且没有人会发现。
 *
 * <p><b>⚠️ 删除接口没有请求体</b>，因此理由无法从请求里取 ——
 * 用 {@code reason} 的静态兜底（"管理员删除敏感词"）。
 * <b>被删词条的原文与历史命中次数会写进 {@code log.info}</b>，
 * 而不是写进快照 —— 因为 {@code operation_log} 长期留存，
 * <b>不该把词库原文抄进去</b>（拿到日志的人就能还原词表）。
 */
@Slf4j
@Tag(name = "07. 敏感词管理", description = "词库列表 / 新增 / 修改 / 删除")
@RestController
@RequiredArgsConstructor
@RequireAdmin
public class WordController {

    private final WordService wordService;

    /**
     * 词库分页查询 —— {@code GET /words}（3.9.1）。
     *
     * <p><b>⭐ 本接口用 {@code page}/{@code size}</b>（不是游标分页）：
     * 管理端需要「跳到第 5 页」「共 128 条」来逐条核对词库。
     */
    @Operation(summary = "敏感词列表",
            description = """
                    分页查询敏感词库，支持按分类、动作、启用状态、关键词筛选。

                    **⭐ 本接口用 `page` / `size` 普通分页**（`page` 从 1 起，默认 1 / 20、最大 100）：
                    管理端需要「跳到第 5 页」「共 128 条」这类信息来逐条核对词库；
                    且词库变动频率低，不会有信息流的「翻页跳动」问题。
                    **分页方式应按场景选，不要全站一刀切。**

                    **`hitCount` 是词库优化的核心依据**：
                    · **长期零命中**的词可能是废词（写错字、规则过时），该清理
                    · **高命中**的词需要检查是否误伤（尤其 `intercept` / `reject` 档）

                    ⚠️ 筛选参数会**校验而不是静默忽略**：若传了 `category=abuse1`（打错字）
                    却被忽略，管理员会看到全量词库并以为「筛出这么多」，从而做出错误判断。
                    """)
    @GetMapping("/words")
    public Result<PageResult<WordResponse>> listWords(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Result.success(wordService.listWords(keyword, category, action, enabled, page, size));
    }

    /**
     * 新增词条 —— {@code POST /words}（3.9.2）。
     */
    @Operation(summary = "新增敏感词",
            description = """
                    新增词条，支持 exact / contains / regex 三种匹配方式、四档命中动作。

                    **⭐⭐ 正则必须先通过编译校验**：`matchType=regex` 时服务端先 `Pattern.compile()`，
                    非法正则返回 `10001`。这不是善意校验 ——
                    非法正则会**在重建自动机时抛异常，导致整个词库加载失败、全站检测瘫痪**。
                    一个错误的词条能废掉整套治理能力。

                    **⭐⭐ 响应里的 `reloaded` / `reloadCostMs`**：
                    词条入库后会重建 AC 自动机。管理员最关心「我加的这个词生效了吗」，
                    而这与「数据存进库了没有」是**两件独立的事**。

                    **⚠️ 重建失败时仍然返回 `code=0` 且 `reloaded=false`**（文档 3.9.2 要求）：
                    数据写入是成功的，回滚只会让管理员反复重试、把数据搞乱。
                    正确做法是如实告知「已保存但未生效」，定时任务（每 60 秒比对版本号）会补偿。

                    **`remark` 必填**（文档标选填，本实现收紧）：
                    它同时是操作日志的理由 —— `operation_log.reason` 是 NOT NULL，
                    若为空则日志插入失败**并被静默吞掉**，这次变更就没有审计记录。

                    **错误码**：`10001`（正则非法 / 分类或动作取值非法）·
                    `20004`（同分类下词条已存在，唯一索引 `uk_word_category`）。
                    """)
    @LogOperation(action = "EDIT_WORD", target = "word", reason = "#request.remark")
    @PostMapping("/words")
    public Result<WordSaveResponse> createWord(@Valid @RequestBody WordSaveRequest request) {
        return Result.success(wordService.createWord(request));
    }

    /**
     * 修改词条 —— {@code PUT /words/{id}}（3.9.3）。
     */
    @Operation(summary = "修改敏感词",
            description = """
                    修改词条（可改词内容、匹配方式、分类、动作、启用状态）。路径参数 `{id}` 为词条 ID。

                    **⭐⭐ 误伤时优先「降级动作」而不是删词**（文档 3.9.3 的运营原则）：
                    例如某词原本 `action=intercept` 导致正常内容被拦，
                    应改为 `action=log`（只记录不拦截）观察一段时间再决定；
                    **直接删词会让这个词再次畅通无阻地被使用。**

                    **⭐ 改动作不影响已发布内容**：词库只作用于**新提交**的内容。
                    已发布内容不会因为词库变更被追溯处理 ——
                    追溯需要单独的内容巡检任务，本项目不做（避免「历史内容被批量屏蔽」引发投诉）。

                    ⚠️ `hitCount` 不因修改而清零：它是历史累计命中，改了动作/分类不代表过去没拦过。

                    **错误码**：`10001`（正则非法 / 取值非法）· `10004`（词条不存在）·
                    `20004`（改后与同分类其他词条重复）。
                    """)
    @LogOperation(action = "EDIT_WORD", target = "word",
            reason = "#request.remark", targetId = "#id")
    @PutMapping("/words/{id}")
    public Result<WordSaveResponse> updateWord(@PathVariable Long id,
                                               @Valid @RequestBody WordSaveRequest request) {
        return Result.success(wordService.updateWord(id, request));
    }

    /**
     * 删除词条 —— {@code DELETE /words/{id}}（3.9.4）。
     */
    @Operation(summary = "删除敏感词",
            description = """
                    **物理删除**（文档 3.9.4）：词库不是用户数据，无需留痕 ——
                    变更本身已在 `operation_log` 有记录。
                    留着 `enabled=0` 的僵尸词条会让词库越来越难维护。

                    **⭐ 删除前建议先看 `hitCount`**：管理端确认框应显示
                    「这个词曾拦截过 N 次」，避免误删有效词条。
                    被删词条的原文与历史命中次数会写进服务端日志作为证据，
                    **但不会进审计快照** —— `operation_log` 长期留存，
                    不该把词库原文抄进去（拿到日志的人就能还原词表）。

                    **错误码**：`10004`（词条不存在）。
                    """)
    @LogOperation(action = "EDIT_WORD", target = "word",
            reason = "管理员删除敏感词条", targetId = "#id")
    @DeleteMapping("/words/{id}")
    public Result<WordSaveResponse> deleteWord(@PathVariable Long id) {
        return Result.success(wordService.deleteWord(id));
    }

    /**
     * 词条匹配测试 —— {@code POST /words/test}（3.9.5）。
     *
     * <p><b>⚠️ 本接口<b>不</b>标 {@code @LogOperation}</b>：它是<b>只读</b>的调试操作，
     * 不改变任何数据。若也记 {@code EDIT_WORD}，审计日志会被"管理员试了 50 次词"
     * 淹没，而<b>真正需要追溯的变更反而找不到了</b>。
     *
     * <p><b>⚠️ 路由顺序</b>：{@code POST /words/test} 与 {@code POST /words}（新增）不冲突
     * （后者无路径段）；但与本类的 {@code PUT/DELETE /words/{id}} 路径形态相近。
     * Spring 的路径匹配中<b>字面量段优先于路径变量</b>，因此 {@code /words/test}
     * 不会被 {@code /{id}} 抢走。测试里有专门用例守着这一点。
     */
    @Operation(summary = "词条匹配测试",
            description = """
                    输入一段文本，返回命中的词条、分类、动作与位置。
                    用于验证词库效果、调试变体规则、排查误伤。

                    **⭐⭐ `normalizedText` 是本接口最有价值的部分**：
                    变体归一化会把文本改写（全角转半角、去间隔符、转小写），
                    管理员**只有看到归一化后的文本，才能理解「为什么这个词被命中了」**。
                    否则会出现「我测的文本里明明没有这个词，怎么命中了」的困惑。

                    例：输入 `傻*逼` → `normalizedText` 显示 `傻逼`、`matchedForm` 显示 `傻逼`
                    —— 管理员立刻明白是**间隔符被去掉了**。

                    **⭐ `matchType` 字段（本实现补充）**：区分
                    `contains` / `exact` / `regex`（字面命中）与 `pinyin`（拼音变体命中）。
                    两者的处置规则**完全不同**：拼音命中的动作被限制在人工复核以内
                    （谐音只记 `log`）。若不能区分，管理员会以为「词条配错了」，
                    实际是「拼音命中被降级了」。

                    **⭐ `wordVersion` 字段（本实现补充）**：回答「这次测试用的是哪一版词库」。
                    刚加完词却测不出命中时，第一个要排除的就是「内存词库还没被替换」。

                    **`finalAction` 取所有命中里最严重的动作**：若同时命中 `replace` 和 `intercept`，
                    最终动作是 `intercept`。**严重度：`reject` > `intercept` > `replace` > `log`。**

                    **`costMs` 顺带测性能**：正常应在 50ms 内；可能为 `0`（表示不足 1ms，是诚实的）。

                    **⚠️ 本接口只读**：不落库、**不影响 `hitCount`** ——
                    测试不该污染统计，否则反复调试会把某词的命中数刷高，
                    让「命中次数」这个优化依据失真。

                    **错误码**：`10001`（文本为空或超 2000 字）。
                    """)
    @PostMapping("/words/test")
    public Result<WordTestResponse> testWord(@Valid @RequestBody WordTestRequest request) {
        return Result.success(wordService.testWord(request.getText()));
    }
}
