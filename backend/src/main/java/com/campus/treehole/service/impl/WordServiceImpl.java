package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.dto.request.WordSaveRequest;
import com.campus.treehole.dto.response.WordTestResponse;
import com.campus.treehole.filter.MatchResult;
import com.campus.treehole.dto.response.WordCheckResult;
import com.campus.treehole.dto.response.WordResponse;
import com.campus.treehole.dto.response.WordSaveResponse;
import com.campus.treehole.entity.SensitiveWord;
import com.campus.treehole.enums.WordAction;
import com.campus.treehole.enums.WordCategory;
import com.campus.treehole.mapper.SensitiveWordMapper;
import com.campus.treehole.service.WordFilterService;
import com.campus.treehole.service.WordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 敏感词库管理实现（《接口文档.md》3.9.1~3.9.4）。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么这个类可以注入 {@code SensitiveWordMapper}</h2>
 *
 * <p>{@code WordFilterSingleEntryTest} 的规则①要求「只有白名单类能注入词库 Mapper」，
 * 目的是<b>禁止绕过统一检测自己写一套匹配</b>。
 * 本类是<b>词库的写入口</b>（增删改），必须直接读写 {@code sensitive_word}，
 * 因此登记在白名单里 —— <b>它不做任何匹配</b>，只维护词库。
 *
 * <p>⭐ 这个界限很重要：<b>本类绝不判断"用户内容是否违规"</b>，
 * 那是 {@code WordFilterService.check()} 的唯一职责。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么这几个写方法<b>不加</b> {@code @Transactional}</h2>
 *
 * <p>每个方法的数据库操作都<b>只有一条语句</b>（一次 insert / update / delete），
 * 单条语句自身即原子，不需要外层事务。
 *
 * <p>更关键的是：<b>加上 {@code @Transactional} 反而有害</b>——
 * 因为 {@link #reloadAfterWrite()} 必须在<b>数据可见之后</b>才能重建出正确的词库。
 * 若把 reload 放在同一个事务里，它会读到<b>本事务尚未提交</b>的数据，
 * 于是内存里出现一个「库中还不存在（甚至最终被回滚）」的词条 ——
 * <b>内存与数据库不一致，且无法自愈到下次重启</b>。
 *
 * <p>不开启事务时，MyBatis 的每次操作独立提交，
 * reload 读到的一定是<b>已经落库的真实数据</b>。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WordServiceImpl implements WordService {

    private final SensitiveWordMapper sensitiveWordMapper;
    private final WordFilterService wordFilterService;

    /** 分页默认 / 最大条数 */
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    /** 词条测试文本上限（与帖子正文一致，见 WordTestRequest 的说明） */
    private static final int MAX_TEST_TEXT_LENGTH = 2000;

    /** 允许的匹配方式（与 {@code WordSaveRequest.matchType} 的校验保持一致） */
    private static final List<String> ALLOWED_MATCH_TYPES = List.of("exact", "contains", "regex");

    // ==================================================================================
    //  3.9.1 列表
    // ==================================================================================

    /**
     * 词库分页查询 —— {@code GET /words}（3.9.1）。
     *
     * <p><b>⚠️ 筛选参数要校验而不是静默忽略</b>：若管理员传了
     * {@code category=abuse1}（打错字）而服务端直接忽略该条件，
     * 他会看到<b>全量词库</b>并以为"筛出这么多"，从而做出错误判断。
     * 因此非法取值一律 {@code 10001}。
     */
    @Override
    public PageResult<WordResponse> listWords(String keyword, String category, String action,
                                              Boolean enabled, Integer page, Integer size) {
        int pageNo = normalizePage(page);
        int pageSize = normalizeSize(size);

        LambdaQueryWrapper<SensitiveWord> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            wrapper.like(SensitiveWord::getWord, keyword.trim());
        }
        if (category != null && !category.isBlank()) {
            requireValidCategory(category.trim());
            wrapper.eq(SensitiveWord::getCategory, category.trim());
        }
        if (action != null && !action.isBlank()) {
            requireValidAction(action.trim());
            wrapper.eq(SensitiveWord::getAction, action.trim());
        }
        if (enabled != null) {
            wrapper.eq(SensitiveWord::getEnabled, enabled);
        }
        // ⭐ 按更新时间倒序：管理员最常看「刚改过的词」
        wrapper.orderByDesc(SensitiveWord::getUpdatedAt).orderByDesc(SensitiveWord::getId);

        Page<SensitiveWord> result = sensitiveWordMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);

        List<WordResponse> list = new ArrayList<>(result.getRecords().size());
        for (SensitiveWord w : result.getRecords()) {
            list.add(toResponse(w));
        }
        return PageResult.of(list, result.getTotal(), pageNo, pageSize);
    }

    // ==================================================================================
    //  3.9.2 新增
    // ==================================================================================

    @Override
    public WordSaveResponse createWord(WordSaveRequest request) {
        // ---- 1. 取值校验（分类 / 动作 / 匹配方式 / 正则）----
        String category = requireValidCategory(request.getCategory());
        String action = requireValidAction(request.getAction());
        String matchType = requireValidMatchType(request.getMatchType());
        String word = requireValidWord(request.getWord(), matchType);

        // ---- 2. 落库 ----
        LocalDateTime now = LocalDateTime.now();
        SensitiveWord entity = new SensitiveWord();
        entity.setWord(word);
        entity.setMatchType(matchType);
        entity.setCategory(category);
        entity.setAction(action);
        // ⭐ 默认启用：管理员加完词条就期望它生效，不该再多点一次
        entity.setEnabled(request.getEnabled() == null ? Boolean.TRUE : request.getEnabled());
        entity.setHitCount(0L);
        // ⭐ 备注去空白：它同时是审计日志的理由，纯空格会让 NOT NULL 的 reason 变成一串空格
        entity.setRemark(request.getRemark() == null ? null : request.getRemark().trim());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        try {
            sensitiveWordMapper.insert(entity);
        } catch (DuplicateKeyException e) {
            // 唯一索引 uk_word_category(word, category)
            throw new BizException(ErrorCode.DUPLICATE_OPERATION,
                    "该分类下已存在同名词条：" + word);
        }

        log.info("新增敏感词：id={}, word={}, matchType={}, category={}, action={}, enabled={}",
                entity.getId(), word, matchType, category, action, entity.getEnabled());

        return reloadAndBuild(entity.getId());
    }

    // ==================================================================================
    //  3.9.3 修改
    // ==================================================================================

    @Override
    public WordSaveResponse updateWord(Long id, WordSaveRequest request) {
        // ⭐ 用「查出来再改」而不是「直接 update」：既要判存在性（10004），
        //   又要拿到最终状态去校验唯一键冲突（改后可能与同分类别的词重复），
        //   还要在重建前正确保留 hitCount（它不能被一次修改清零）。
        SensitiveWord existing = sensitiveWordMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "词条不存在");
        }

        // ---- 部分更新：null 表示不改 ----
        // ⚠️ 注意 word / matchType / category / action 在请求里是 @NotBlank 的，
        //    因此「修改」接口实际上是**全量**的（前端编辑表单会带全字段）。
        //    这里仍按"传了才改"处理，以便将来支持真正的局部更新。
        String category = existing.getCategory();
        String action = existing.getAction();
        String matchType = existing.getMatchType();
        String word = existing.getWord();

        if (request.getCategory() != null) {
            category = requireValidCategory(request.getCategory());
        }
        if (request.getAction() != null) {
            action = requireValidAction(request.getAction());
        }
        if (request.getMatchType() != null) {
            matchType = requireValidMatchType(request.getMatchType());
        }
        if (request.getWord() != null) {
            word = request.getWord();
        }
        // ⭐ 校验必须用**改后的最终三元组**：把 matchType 改成 regex 时，
        //    要按正则去校验（此时 word 可能是刚改的），否则会放过非法正则
        word = requireValidWord(word, matchType);

        if (request.getEnabled() != null) {
            existing.setEnabled(request.getEnabled());
        }
        if (request.getRemark() != null) {
            existing.setRemark(request.getRemark().trim());
        }
        existing.setWord(word);
        existing.setMatchType(matchType);
        existing.setCategory(category);
        existing.setAction(action);
        existing.setUpdatedAt(LocalDateTime.now());
        // ⚠️ hitCount 不动：它是历史累计命中，不该因为改了动作/分类就清零

        try {
            sensitiveWordMapper.updateById(existing);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE_OPERATION,
                    "该分类下已存在同名词条：" + word);
        }

        log.info("修改敏感词：id={}, word={}, matchType={}, category={}, action={}, enabled={}",
                id, word, matchType, category, action, existing.getEnabled());

        return reloadAndBuild(id);
    }

    // ==================================================================================
    //  3.9.4 删除
    // ==================================================================================

    @Override
    public WordSaveResponse deleteWord(Long id) {
        SensitiveWord existing = sensitiveWordMapper.selectById(id);
        if (existing == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "词条不存在");
        }

        // ⭐⭐⭐ 物理删除（文档 3.9.4）：词库不是用户数据，无需留痕 ——
        //    变更本身已由 @LogOperation 记入 operation_log。
        //    留着 enabled=0 的僵尸词条会让词库越来越难维护。
        //    ⚠️ 但**删之前把命中次数记进日志**：文档要求管理端提示
        //    「这个词曾拦截过 N 次」，避免误删有效词条 —— 日志里留下证据最可靠。
        log.info("删除敏感词：id={}, word={}, category={}, action={}, 历史命中={}",
                id, existing.getWord(), existing.getCategory(), existing.getAction(),
                existing.getHitCount());

        sensitiveWordMapper.deleteById(id);
        return reloadAndBuild(id);
    }

    // ==================================================================================
    //  3.9.5 词条匹配测试
    // ==================================================================================

    /**
     * 词条匹配测试 —— {@code POST /words/test}（3.9.5）。
     *
     * <p><b>⭐⭐ 必须走 {@code WordFilterService.test()}，不许自己拼检测</b>：
     * 这个接口的全部价值在于「<b>测出来的结果 = 线上真实判定</b>」。
     * 若这里另写一条检测路径（哪怕"看起来一样"），
     * 一旦两边有任何细节分叉（归一化顺序、exact 语义、拼音降级……），
     * 管理员就会照着<b>错误的结论</b>去调词库 —— <b>调试工具反过来误导人，比没有更糟</b>。
     *
     * <p><b>⭐⭐ 只读：不落库、不改 {@code hitCount}</b>。
     * 「测试」不该污染统计，否则反复调试的管理员会把某词的命中数刷高，
     * 让"命中次数"这个优化依据失真。
     * <b>注意：{@code WordFilterService} 本身从不写 hitCount</b>
     * （命中统计的写入是另一条独立路径），所以这里天然满足；
     * 但仍需在测试中<b>断言</b>这一点，防止将来有人给检测加上"顺手统计"。
     */
    @Override
    public WordTestResponse testWord(String text) {
        if (text == null || text.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入待测试文本");
        }
        if (text.length() > MAX_TEST_TEXT_LENGTH) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "待测试文本不能超过 " + MAX_TEST_TEXT_LENGTH + " 字");
        }

        // ⭐ 计时只包住检测本身（不含 DTO 组装），否则 costMs 会偏大、失去参考价值
        long startNanos = System.nanoTime();
        WordCheckResult result = wordFilterService.test(text);
        long costMs = Math.round((System.nanoTime() - startNanos) / 1_000_000.0);

        WordTestResponse resp = new WordTestResponse();
        resp.setNormalizedText(result.getNormalizedText());
        resp.setMatched(!result.isClean());
        resp.setFinalAction(result.getAction());
        resp.setCostMs(costMs);
        resp.setWordVersion(result.getWordVersion());

        List<WordTestResponse.MatchItem> items = new ArrayList<>();
        String normalized = result.getNormalizedText() == null ? "" : result.getNormalizedText();
        for (MatchResult m : result.getMatches()) {
            WordTestResponse.MatchItem item = new WordTestResponse.MatchItem();
            item.setWord(m.word());
            item.setMatchType(m.matchType());
            item.setCategory(m.category());
            item.setAction(m.action());
            item.setStart(m.start());
            item.setEnd(m.end());
            item.setMatchedForm(matchedFormOf(m, normalized));
            items.add(item);
        }
        resp.setMatches(items);
        return resp;
    }

    /**
     * 计算「文本中实际命中的片段」。
     *
     * <p><b>⭐⭐ 这个字段是理解归一化的关键</b>：
     * 词条是「傻逼」，用户输入「傻*逼」→ 归一化后文本里是「傻逼」，
     * 因此 {@code matchedForm = "傻逼"}，而 {@code word = "傻逼"}` ——
     * 两者一致，管理员据此明白"间隔符被去掉了"。
     *
     * <p><b>⚠️ 拼音命中没有原文位置</b>（{@code start = -1}）：
     * 此时返回<b>该词条的紧凑拼音</b>（如 {@code jiaweixin}），
     * 明确告诉管理员"是以拼音形式命中的"，
     * 而不是编一个看似合理的下标。
     *
     * @param m          命中
     * @param normalized 归一化后的文本（{@code m.start()/end()} 下标所属的字符串）
     */
    private String matchedFormOf(MatchResult m, String normalized) {
        if (m.start() < 0 || m.end() < 0) {
            // 拼音命中：位置不可对应原文，用"词条的拼音形式"作为说明
            return wordFilterService.pinyinFormOf(m.word());
        }
        int start = Math.max(0, m.start());
        int end = Math.min(normalized.length(), m.end());
        if (start >= end) {
            return normalized.substring(start, end);
        }
        return normalized.substring(start, end);
    }

    // ==================================================================================
    //  重建与校验
    // ==================================================================================

    /**
     * 重建自动机并组装响应。
     *
     * <p><b>⭐⭐ 重建失败绝不回滚数据、也不返回错误码</b>（文档 3.9.2 明确要求）：
     * 数据写入是成功的，回滚只会让管理员反复重试、并把数据搞乱。
     * 正确做法是<b>如实返回「已保存但未生效」</b>（{@code code=0, reloaded=false}），
     * 定时任务（每 60 秒比对版本号）最终会把它带上。
     *
     * <p><b>⚠️ 为什么异常要在这里 catch 住</b>：{@code reload()} 会读库、构建自动机。
     * 若让它抛出去，接口会返回 {@code 500}，管理员以为"保存失败"——
     * <b>而实际上数据已经存好了</b>。那是最容易导致重复操作的一种误导。
     */
    private WordSaveResponse reloadAndBuild(Long wordId) {
        boolean reloaded = false;
        Long costMs = null;
        long start = System.currentTimeMillis();
        try {
            wordFilterService.reload();
            costMs = System.currentTimeMillis() - start;
            reloaded = true;
        } catch (Exception e) {
            // ⚠️ 不抛出：数据已落库，重建失败只是"暂时未生效"
            log.error("⭐ 词库已变更但重建自动机失败（数据已保存，等待定时任务补偿）：wordId={}, 耗时={}ms",
                    wordId, System.currentTimeMillis() - start, e);
        }

        WordSaveResponse resp = new WordSaveResponse();
        resp.setWordId(wordId);
        resp.setReloaded(reloaded);
        resp.setReloadCostMs(costMs);
        return resp;
    }

    /**
     * 校验词条内容，并在 {@code matchType = regex} 时**试编译正则**。
     *
     * <p><b>⭐⭐ 为什么这条校验是硬性的</b>：非法正则会<b>在重建自动机时抛异常，
     * 导致整个词库加载失败</b> —— 全站内容检测瘫痪。
     * 一个错误的词条能废掉整套治理能力，因此必须在<b>写库之前</b>拦住。
     *
     * <p>（构建侧也会 catch 掉坏正则并跳过该词条，那是"最后一道保险"；
     * 但那是<b>降级</b>，会让该规则静默失效 —— 所以入口必须先拒。）
     */
    private String requireValidWord(String word, String matchType) {
        if (word == null || word.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入词条内容");
        }
        String trimmed = word.trim();
        if (trimmed.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请输入词条内容");
        }
        if (trimmed.length() > 128) {
            throw new BizException(ErrorCode.PARAM_ERROR, "词条内容不能超过 128 字");
        }
        // ⭐ 归一化后为空的词条（如只有一个间隔符 "*"）永远匹配不到任何东西（保留原意）
        if (trimmed.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "词条内容不能只有空白字符");
        }
        if ("regex".equals(matchType)) {
            try {
                Pattern.compile(trimmed, Pattern.CASE_INSENSITIVE);
            } catch (PatternSyntaxException e) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "正则表达式非法：" + e.getDescription());
            }
        }
        return trimmed;
    }

    private String requireValidMatchType(String matchType) {
        if (matchType == null || matchType.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择匹配方式");
        }
        String v = matchType.trim();
        if (!ALLOWED_MATCH_TYPES.contains(v)) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "匹配方式只能是 exact / contains / regex");
        }
        return v;
    }

    /** 校验分类取值（复用枚举，避免在此另写一份取值表） */
    private String requireValidCategory(String category) {
        if (category == null || category.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择分类");
        }
        String v = category.trim();
        if (WordCategory.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR, "分类取值非法：" + v);
        }
        return v;
    }

    /** 校验动作取值（复用枚举，**严重度定义只有 {@code WordFilterContext.severityOf} 一处**） */
    private String requireValidAction(String action) {
        if (action == null || action.isBlank()) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请选择命中动作");
        }
        String v = action.trim();
        if (WordAction.fromCode(v) == null) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "命中动作只能是 log / replace / intercept / reject");
        }
        return v;
    }

    private int normalizePage(Integer page) {
        if (page == null) {
            return 1;
        }
        if (page < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "page 必须从 1 开始");
        }
        return page;
    }

    private int normalizeSize(Integer size) {
        if (size == null) {
            return DEFAULT_PAGE_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > MAX_PAGE_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + MAX_PAGE_SIZE);
        }
        return size;
    }

    private WordResponse toResponse(SensitiveWord w) {
        WordResponse r = new WordResponse();
        r.setWordId(w.getId());
        r.setWord(w.getWord());
        r.setMatchType(w.getMatchType());
        r.setCategory(w.getCategory());
        r.setAction(w.getAction());
        r.setEnabled(w.getEnabled());
        r.setHitCount(w.getHitCount());
        r.setRemark(w.getRemark());
        r.setCreatedAt(w.getCreatedAt());
        r.setUpdatedAt(w.getUpdatedAt());
        return r;
    }
}
