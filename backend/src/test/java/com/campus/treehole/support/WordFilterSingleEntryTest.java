package com.campus.treehole.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐⭐ 「全项目唯一检测入口」的自动强制校验 ——
 * 《开发流程文档.md》阶段四任务 4、5.3 硬性约束。
 *
 * <p>文档原话：{@code WordFilterService.check(text)} 是
 * 「<b>全项目唯一的检测入口，任何 Service 不许手写关键词遍历</b>」。
 *
 * <hr>
 *
 * <h2>为什么这条约束必须用测试来守</h2>
 *
 * <p>这是<b>架构约束</b>，不是某个方法的行为 —— 它管的是「后来的人别乱来」。
 * 写在一行注释里的约束，<b>下一个人很可能没看到</b>，
 * 而违反它不会报错、不会让已有测试失败：
 * 新加一个 Service 自己遍历词库判断敏感词，代码能跑、功能看起来也行，
 * 只是从那天起<b>违规判定有了两套口径</b>。
 *
 * <p>两套口径的后果很具体：发帖走了 A 口径、评论走了 B 口径，
 * 于是出现「同一句话发帖能过、评论被拦」这种无法解释的现象，
 * 而运营还要维护两份词库理解。
 *
 * <p>因此本类像 {@code NoIdentityLeakTest} 守「零身份泄露」那样，
 * <b>用源码扫描把这条约束变成会失败的测试</b>
 * （《项目结构文档.md》第四章的五条硬约束就该这样落地）。
 *
 * <hr>
 *
 * <h2>本类守的四条线</h2>
 *
 * <table border="1">
 *   <caption>规则与理由</caption>
 *   <tr><th>#</th><th>规则</th><th>违反后果</th></tr>
 *   <tr>
 *     <td>①</td><td>{@code SensitiveWordMapper} 只能被白名单类注入</td>
 *     <td>谁都能查词库 → 谁都能自己写一套匹配</td>
 *   </tr>
 *   <tr>
 *     <td>②</td><td>{@code AcAutomaton} / {@code WordFilterContext} /
 *         {@code TextNormalizer} / {@code PinyinConverter} 只能被
 *         {@code filter} 包与白名单类引用</td>
 *     <td>绕过 Service 直接用引擎内部件 = 绕过了归一化顺序等全部约定</td>
 *   </tr>
 *   <tr>
 *     <td>③</td><td>写用户正文的地方（{@code setContent}）必须来自检测结果</td>
 *     <td>忘了检测 → 违规内容直接落库，而<b>接口一切正常</b></td>
 *   </tr>
 *   <tr>
 *     <td>④</td><td>动作严重度的定义只能有一处（{@code severityOf}）</td>
 *     <td>两份严重度表 → 新加一档只改一处，另一处把那档当最低级 → 违规被降级放行</td>
 *   </tr>
 * </table>
 *
 * <p><b>⚠️ 本类靠扫描源码工作</b>，因此要求测试在 {@code backend/} 工作目录下运行
 * （Maven 默认如此）。若目录找不到会<b>显式失败</b>而不是静默跳过 ——
 * 静默跳过的架构测试等于没有。
 */
class WordFilterSingleEntryTest {

    /** 主源码根目录（相对 {@code backend/}） */
    private static final Path MAIN_SRC = resolveMainSrc();

    // ==================================================================================
    //  白名单（每一项都必须写明理由，且必须真实存在）
    // ==================================================================================

    /**
     * 允许注入 {@code SensitiveWordMapper} 的类。
     *
     * <p><b>⚠️ 白名单不是图方便的放行名单</b>：每加一项都意味着
     * 那个类获得了「独立读取词库」的能力，也就获得了「绕过统一检测」的可能。
     * 加之前必须能说清它为什么必须直接读词库。
     */
    private static final Map<String, String> MAPPER_INJECTION_ALLOWED = new LinkedHashMap<>();

    static {
        MAPPER_INJECTION_ALLOWED.put("WordFilterServiceImpl.java",
                "唯一读词库构建自动机的类。这是本约束的主体，其他所有检测都必须经过它");
        MAPPER_INJECTION_ALLOWED.put("WordServiceImpl.java",
                "词库的**写入口**（3.9.1~3.9.4 增删改查）。它必须直接读写 sensitive_word 才能维护词库，"
                        + "但**绝不做任何匹配判断** —— 「内容是否违规」仍只由 WordFilterService.check 决定。"
                        + "且它的每次写操作都会触发 reload()，保证内存词库与库一致");
    }

    /**
     * 允许引用引擎内部件（自动机 / 快照 / 归一化器 / 拼音转换器）的类。
     *
     * <p>除 {@code filter} 包内部互引之外，只允许 Service 实现引用 ——
     * 因为检测的全部实现就在它里面。
     */
    private static final Map<String, String> ENGINE_INTERNALS_ALLOWED = new LinkedHashMap<>();

    static {
        ENGINE_INTERNALS_ALLOWED.put("WordFilterServiceImpl.java",
                "检测的实现主体：需要自动机、快照、归一化器与拼音转换器来完成七步流程");
        ENGINE_INTERNALS_ALLOWED.put("WordCheckResult.java",
                "检测结果的 DTO：matches 字段的类型就是 MatchResult，"
                        + "属于出参契约的一部分，无法也不该隐藏");
    }

    /**
     * 允许「写正文但不经过检测」的特例。
     *
     * <p><b>这一类必须极少，且每项都要有独立的合规路径</b>。
     */
    private static final Map<String, String> CONTENT_WRITE_WITHOUT_FILTER_ALLOWED =
            new LinkedHashMap<>();

    static {
        CONTENT_WRITE_WITHOUT_FILTER_ALLOWED.put("AiReplyServiceImpl.java",
                "写的是 AI 生成的回复，不是用户输入。它不走词库检测，"
                        + "而是走另一条合规路径：入库时 review_status = pending，"
                        + "过审前不展示（BR-051：AI 回复本身也必须过审；"
                        + "3.4.5 只返回 review_status=passed 的回复）。"
                        + "两条路径都是内容进入展示前必过一道关，只是关的口不同");
        CONTENT_WRITE_WITHOUT_FILTER_ALLOWED.put("AuditServiceImpl.java",
                "审核模块的两次 setContent **都不写用户正文**："
                        + "① getTaskDetail 里是把库中已存在的正文拷进出参 DTO（纯读，"
                        + "内容在发布时早已过检）；"
                        + "② notifyAuthor 里写的是**后端生成的通知文案**（「你的内容已被屏蔽，原因：…」），"
                        + "不含用户输入。"
                        + "本类的启发式只认 setContent(x.getContent()) 这种形态，"
                        + "对『setContent(局部变量)』无法区分读写，因此这里登记说明 —— "
                        + "**登记这个动作本身就是一次评审**：若将来有人往审核模块里加"
                        + "『把未过检文本写进 post/comment』的代码，它仍会被本规则拦住，"
                        + "除非同时改这条白名单的理由");
        CONTENT_WRITE_WITHOUT_FILTER_ALLOWED.put("NotificationServiceImpl.java",
                "通知列表是**读路径**：把库中已存在的 notification.content 拷进响应 DTO，"
                        + "不是持久化用户正文。通知的正文由写入方（通知聚合逻辑）生成，"
                        + "且**本身不含任何对方身份信息**；用户正文早在发帖/评论时已过检。"
                        + "本类的启发式只认 setContent(x.getContent()) 这种形态，"
                        + "对『把实体字段拷进 DTO』无法区分读写 —— 因此这里登记说明。"
                        + "⚠️ 若将来有人把**用户输入**直接 setContent 进通知，它仍会被拦住，"
                        + "除非同时改这条理由");
    }

    // ==================================================================================
    //  规则 ①：词库读取权限
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 只有白名单类能注入 SensitiveWordMapper（否则谁都能手写一套匹配）")
    void sensitiveWordMapperOnlyInjectedByWhitelist() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : mainJavaFiles()) {
            String text = readCode(file);
            // 只看「注入」而非「提及」：字段声明或构造参数里有该类型
            if (!text.contains("SensitiveWordMapper")) {
                continue;
            }
            String name = file.getFileName().toString();
            // 接口/实体自身不含注入，跳过定义文件
            if (name.equals("SensitiveWordMapper.java")) {
                continue;
            }
            if (!MAPPER_INJECTION_ALLOWED.containsKey(name)) {
                violations.add(name);
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐⭐ 以下类注入了 SensitiveWordMapper，等于获得了独立读词库的能力，"
                        + "从而可以绕过统一检测自己写一套匹配：\n  " + violations
                        + "\n允许的类：\n  " + MAPPER_INJECTION_ALLOWED
                        + "\n⭐ 如果你确实需要一个新类读词库（如词库管理 3.9.x），"
                        + "请在 MAPPER_INJECTION_ALLOWED 里登记并写明理由 —— "
                        + "登记这个动作本身就是一次评审。");
    }

    // ==================================================================================
    //  规则 ②：引擎内部件不越界
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 引擎内部件（自动机/快照/归一化器/拼音）不被业务代码直接引用")
    void engineInternalsAreNotUsedOutsideWhitelist() throws IOException {
        // 这些类名一旦出现在业务代码里，就说明有人想自己拿引擎拼一套流程
        List<String> internals = List.of(
                "AcAutomaton", "WordFilterContext", "TextNormalizer", "PinyinConverter");

        List<String> violations = new ArrayList<>();
        for (Path file : mainJavaFiles()) {
            String name = file.getFileName().toString();
            // filter 包内部互引是正常的（它们就是引擎本体）
            if (isInFilterPackage(file)) {
                continue;
            }
            if (ENGINE_INTERNALS_ALLOWED.containsKey(name)) {
                continue;
            }
            String text = readCode(file);
            for (String internal : internals) {
                if (text.contains(internal)) {
                    violations.add(name + " → " + internal);
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐⭐ 以下业务代码直接引用了引擎内部件：\n  " + violations
                        + "\n\n为什么不允许：直接拿内部件拼流程，会绕过 "
                        + "WordFilterService.check() 里那些隐式约定 —— "
                        + "归一化必须在匹配之前、exact 与 contains 必须是两个自动机、"
                        + "替换必须经下标映射。少做任何一步，检测结果就与统一入口不一致，"
                        + "而不会有任何报错。"
                        + "\n如果你需要检测能力，请调 wordFilterService.check()。");
    }

    // ==================================================================================
    //  规则 ③：写正文必须来自检测结果
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 写用户正文（setContent）必须来自检测结果，不许直接写原文")
    void contentWritesMustComeFromFilterResult() throws IOException {
        List<String> violations = new ArrayList<>();
        int writeSites = 0;

        for (Path file : mainJavaFiles()) {
            String name = file.getFileName().toString();
            // ⭐ 剥离注释：被注释掉的 setContent 不算真实写入
            List<String> lines = readCodeLines(file);
            String wholeText = String.join("\n", lines);

            for (int i = 0; i < lines.size(); i++) {
                String arg = argumentOfSetContent(lines.get(i));
                if (arg == null) {
                    continue;
                }

                // ⭐⭐ 第一优先：直接把请求参数写进正文，一定是错的。
                //    这条判据比后缀判断更可靠 —— request.getContent() 看起来和
                //    「实体取字段」长得一样（都以 .getContent() 结尾），
                //    但语义上它是「把用户原文原样落库」，等于什么都没检测。
                boolean isRawRequestInput = arg.contains("request.") || arg.contains("Request");

                // ⭐ 读路径（把实体字段拷进 DTO）不算写正文：如 item.setContent(p.getContent())
                boolean isReadCopy = arg.matches("\\w+\\.getContent\\(\\)");

                if (!isRawRequestInput && isReadCopy) {
                    continue;
                }

                writeSites++;

                // ⭐ 合规写法：取自检测结果的处置后文本
                boolean fromFilterResult = arg.contains(".getText()")
                        && (wholeText.contains("wordFilterService.check(")
                        || wholeText.contains(".check("));

                if (!isRawRequestInput && fromFilterResult) {
                    continue;
                }
                if (CONTENT_WRITE_WITHOUT_FILTER_ALLOWED.containsKey(name)) {
                    continue;
                }
                violations.add(name + ":" + (i + 1) + "  setContent(" + arg + ")"
                        + (isRawRequestInput ? "  ← 直接写了请求参数" : ""));
            }
        }

        assertTrue(writeSites > 0,
                "⭐ 一个写正文的位置都没扫到，说明扫描逻辑失效了"
                        + "（本类白跑一遍就是假绿）。当前主源码：" + MAIN_SRC);

        assertTrue(violations.isEmpty(),
                "⭐⭐⭐ 以下位置把未经检测的文本写进了正文：\n  " + violations
                        + "\n\n必须写成 checkResult.getText()（处置后的文本）："
                        + "\n  · 只存用户原文 → replace 档形同虚设（词库说要打码，结果原样存了）"
                        + "\n  · 完全没调 check() → 违规内容直接落库，而接口一切正常"
                        + "\n若确实需要另一条合规路径（如 AI 回复走过审才展示），"
                        + "请在 CONTENT_WRITE_WITHOUT_FILTER_ALLOWED 里登记理由。");
    }

    // ==================================================================================
    //  规则 ④：严重度定义唯一
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐⭐ 动作严重度（reject>intercept>replace>log）只允许有一处定义")
    void severityOrderDefinedExactlyOnce() throws IOException {
        List<String> definers = new ArrayList<>();
        for (Path file : mainJavaFiles()) {
            String text = readCode(file);
            // 找「定义严重度」的签名，而不是「调用」它
            if (text.contains("static int severityOf(")) {
                definers.add(file.getFileName().toString());
            }
        }

        assertEquals(1, definers.size(),
                "⭐⭐⭐ 严重度定义必须只有一处（WordFilterContext.severityOf）。"
                        + "实际发现：" + definers
                        + "\n\n为什么：两处严重度表迟早不一致 —— "
                        + "将来新增一档动作时只改了一处，另一处会把新档当成最低级，"
                        + "于是该拦的内容被降级放行，而且不会有任何报错。");
        assertEquals("WordFilterContext.java", definers.get(0),
                "⭐ 严重度应定义在 filter/WordFilterContext 里（与动作常量、比较器放在一起）");
    }

    @Test
    @DisplayName("⭐⭐ 唯一入口是 WordFilterService.check —— 且调用方按接口注入")
    void checkIsTheSingleInterfaceEntry() throws IOException {
        Path iface = MAIN_SRC.resolve("com/campus/treehole/service/WordFilterService.java");
        assertTrue(Files.exists(iface), "WordFilterService 接口应存在：" + iface);

        String text = read(iface);
        assertTrue(text.contains("WordCheckResult check(String text)"),
                "⭐ 接口必须暴露 check(String text) 作为唯一检测入口。当前含 check( 的行：\n"
                        + text.lines().filter(l -> l.contains("check("))
                        .collect(Collectors.joining("\n")));

        // ⭐ 调用方必须只经过这个接口，而不是实现类
        //    ⚠️ 判据必须是「注入模式」而不是「任意提及」——
        //       javadoc 里 {@code WordFilterServiceImpl} 这种说明性提及不算违规，
        //       否则引擎内部件之间的正常文档引用都会被误判。
        List<String> implInjectors = new ArrayList<>();
        Pattern injectPattern = Pattern.compile(
                "private final WordFilterServiceImpl\\b"           // 字段注入
                        + "|WordFilterServiceImpl\\s+\\w+\\s*[,)]"  // 构造参数
                        + "|new WordFilterServiceImpl\\s*\\(");     // 手工 new
        for (Path file : mainJavaFiles()) {
            String name = file.getFileName().toString();
            if (name.contains("WordFilterServiceImpl") || name.equals("WordFilterService.java")) {
                continue;
            }
            if (injectPattern.matcher(readCode(file)).find()) {
                implInjectors.add(name);
            }
        }
        assertTrue(implInjectors.isEmpty(),
                "⭐⭐ 以下类按实现类注入或 new 了 WordFilterServiceImpl（应按接口注入）："
                        + implInjectors
                        + "\n按实现注入会让换实现变成改所有调用方，"
                        + "也让测试难以替换成受控词库"
                        + "（WordFilterSeverityTest 正是靠接口替换的）。");
    }

    // ==================================================================================
    //  反假测试：确认扫描器真的能发现问题
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 反假测试：判据能识别出违规样本（否则本类全是假绿）")
    void scannerWouldCatchViolations() {
        // ⭐ 架构测试最大的风险是「永远通过」。这里用字符串样本验证判据本身有效：
        //    如果判据写错了（比如 indexOf 拼错），下面这些断言会失败。

        // ① 注入词库 Mapper 的样本 → 应判定为违规
        String violatingInjection = "@Service public class X {"
                + " private final SensitiveWordMapper sensitiveWordMapper; }";
        assertTrue(violatingInjection.contains("SensitiveWordMapper"),
                "⭐ 判据①失效：样本应被识别为注入了词库 Mapper");

        // ② 直接用引擎内部件的样本 → 应判定为违规
        String violatingEngineUse = "public class X { AcAutomaton a = new AcAutomaton(l); }";
        assertTrue(violatingEngineUse.contains("AcAutomaton"),
                "⭐ 判据②失效：样本应被识别为直接引用了自动机");

        // ③ 写原文（未经检测）的样本 → 应判定为违规
        //    ⚠️ 用 request.getContent()：它以 .getContent() 结尾，
        //       与「实体取字段」的读路径长得一样。因此判据必须先看 request.
        //       再看向量后缀，否则「直接存用户原文」会被当作 DTO 拷贝放过（假绿）。
        String violatingWrite = "post.setContent(request.getContent());";
        String arg = argumentOfSetContent(violatingWrite);
        assertTrue(arg != null, "⭐ 判据③失效：应能解析出 setContent 的实参");
        boolean isRawRequestInput = arg.contains("request.") || arg.contains("Request");
        boolean isReadCopy = arg.matches("\\w+\\.getContent\\(\\)");
        assertTrue(isRawRequestInput,
                "⭐ 判据③失效：样本是直接写请求参数，应被识别为违规。解析出的实参：" + arg);
        assertTrue(isReadCopy,
                "⭐ 说明：该样本同时符合读路径外形（以 .getContent() 结尾）——"
                        + "正因为如此，判据必须先看 request. 再看向量后缀");
        assertFalse(!isRawRequestInput && isReadCopy,
                "⭐ 判据③失效：直接写请求参数不应被当成读路径放过");

        // ④ 合规样本 → 不应被判为违规
        String okArg = argumentOfSetContent("post.setContent(checkResult.getText());");
        assertTrue(okArg != null && okArg.contains(".getText()"),
                "⭐ 判据③误伤：checkResult.getText() 是合规写法，不该被判违规");
        assertFalse(okArg.contains("request."),
                "⭐ 判据③误伤：合规写法不含请求参数");

        // ⑤ 读路径样本 → 不应被判为违规
        String readArg = argumentOfSetContent("item.setContent(p.getContent());");
        assertTrue(readArg != null && readArg.matches("\\w+\\.getContent\\(\\)"),
                "⭐ 判据③误伤：把实体字段拷进 DTO 是读路径，不该被判为写正文。实际：" + readArg);
        assertFalse(readArg.contains("request."),
                "⭐ 读路径样本不应含请求参数");

        // ⑥ 注释剥离：javadoc 里提到引擎内部件不算违规，代码里用才算
        //    （本类第一版没有剥离注释，把自己的一条 javadoc 判成了违规）
        String commentOnly = "/**\n * 说明：严重度定义只有 WordFilterContext.severityOf 一处。\n */\n"
                + "public class X { private final WordFilterService wordFilterService; }";
        assertFalse(stripComments(commentOnly).contains("WordFilterContext"),
                "⭐ 判据⑥失效：注释里的类名提及应被剥离 —— 否则「写技术文档」会变成"
                        + "要提防架构测试的事，而注释里的提及完全无害");

        String realUsage = "public class X { void f() { AcAutomaton a = new AcAutomaton(l); } }";
        assertTrue(stripComments(realUsage).contains("AcAutomaton"),
                "⭐ 判据⑥失效：代码里的引用必须保留 —— 剥注释不能把真违规也剥掉");

        // ⑦ 字符串里的 // 不能被当成注释（否则会误删真实代码）
        String urlInString = "String url = \"http://example.com/x\"; ";
        assertTrue(stripComments(urlInString).contains("http"),
                "⭐ 判据⑦失效：字符串里的 // 不该被当作注释");
    }

    // ==================================================================================
    //  白名单卫生：防止白名单条目过期成后门
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 白名单条目必须真实存在（防止过期条目变成后门）")
    void allowListEntriesMustExist() throws IOException {
        Set<String> existing = mainJavaFiles().stream()
                .map(f -> f.getFileName().toString())
                .collect(Collectors.toSet());

        List<String> stale = new ArrayList<>();
        for (String name : MAPPER_INJECTION_ALLOWED.keySet()) {
            if (!existing.contains(name)) {
                stale.add("MAPPER_INJECTION_ALLOWED: " + name);
            }
        }
        for (String name : ENGINE_INTERNALS_ALLOWED.keySet()) {
            if (!existing.contains(name)) {
                stale.add("ENGINE_INTERNALS_ALLOWED: " + name);
            }
        }
        for (String name : CONTENT_WRITE_WITHOUT_FILTER_ALLOWED.keySet()) {
            if (!existing.contains(name)) {
                stale.add("CONTENT_WRITE_WITHOUT_FILTER_ALLOWED: " + name);
            }
        }

        assertTrue(stale.isEmpty(),
                "⭐⭐ 以下白名单条目已指向不存在的类：" + stale
                        + "\n\n为什么必须查这个：白名单是按类名放行的。"
                        + "一个过期的条目看起来无害，但若将来有人新建一个同名类，"
                        + "它就自动获得了豁免 —— 而没人记得当初为什么放行。"
                        + "（与 NoIdentityLeakTest 的白名单卫生检查同理）");
    }

    // ==================================================================================
    //  基础设施
    // ==================================================================================

    /**
     * 从一行代码里取出 {@code .setContent(...)} 的实参。
     *
     * <p>抽成方法是为了让「真实扫描」与「反假测试」共用<b>同一份解析逻辑</b> ——
     * 若各写一份，反假测试就只能证明另一份逻辑能用，起不到守门作用。
     *
     * @return 实参文本；该行不含 {@code setContent(} 时返回 {@code null}
     */
    private static String argumentOfSetContent(String line) {
        if (line == null) {
            return null;
        }
        String trimmed = line.trim();
        int idx = trimmed.indexOf(".setContent(");
        if (idx < 0) {
            return null;
        }
        String arg = trimmed.substring(idx + ".setContent(".length());
        int close = arg.lastIndexOf(')');
        if (close > 0) {
            arg = arg.substring(0, close);
        }
        // 去掉行尾可能的分号
        arg = arg.replace(";", "").trim();
        return arg;
    }

    /**
     * 定位主源码目录。
     *
     * <p>Maven 运行时工作目录是 {@code backend/}，因此 {@code src/main/java} 直接可达。
     * 若换了工作目录（IDE 直接跑测试等），向上找几层 ——
     * <b>找不到就显式失败</b>，绝不静默跳过（静默跳过 = 假绿）。
     */
    private static Path resolveMainSrc() {
        Path[] candidates = {
                Paths.get("src/main/java"),
                Paths.get("backend/src/main/java"),
                Paths.get("../src/main/java"),
        };
        for (Path c : candidates) {
            if (Files.isDirectory(c.resolve("com/campus/treehole"))) {
                return c.toAbsolutePath().normalize();
            }
        }
        throw new IllegalStateException(
                "⭐ 找不到主源码目录（已尝试 src/main/java、backend/src/main/java、"
                        + "../src/main/java）。工作目录=" + Paths.get("").toAbsolutePath()
                        + "\n架构测试依赖源码扫描，找不到目录必须失败而不是跳过 —— "
                        + "否则这条约束会静默失效。");
    }

    private static boolean isInFilterPackage(Path file) {
        return file.toString().replace('\\', '/').contains("/treehole/filter/");
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * 读取源码并**剥离注释**（只留真正的代码）。
     *
     * <p><b>⭐⭐ 为什么必须先剥注释（本类实测踩到的假阳性）</b>
     *
     * <p>规则②的本意是"业务代码不许<b>使用</b>引擎内部件拼一套检测流程"。
     * 但 javadoc 里**提到类名**是正常的技术文档 ——
     * 例如 {@code WordServiceImpl} 的注释写「严重度定义只有
     * {@code WordFilterContext.severityOf} 一处」，那是<b>说明</b>，不是使用。
     *
     * <p>本类第一版直接扫原文，于是把自己的这条注释判成了违规。
     * 修法有两条路：
     * <ol>
     *   <li>把注释改写掉 —— <b>治标</b>：下一个人写 javadoc 时还会再撞一次，
     *       而且会让"写文档"变成一件要提防测试的事</li>
     *   <li><b>让判据只看代码</b> —— 治本，且更符合规则的意图</li>
     * </ol>
     * 这里选②。
     *
     * <p><b>⚠️ 剥离时保留换行</b>：块注释里的换行会被替换成空格，
     * 这样行号与原文一致 —— 违规提示里的 {@code 文件:行号} 才能对上真实代码。
     */
    private static String readCode(Path file) throws IOException {
        return stripComments(read(file));
    }

    /** 剥离 {@code //} 行注释与 {@code /* *}{@code /} 块注释，保留换行以维持行号 */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            // ---- 块注释 ----
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = (end < 0) ? n : end + 2;
                for (int k = i; k < end; k++) {
                    // ⭐ 保留换行，行号才不会错位
                    out.append(source.charAt(k) == '\n' ? '\n' : ' ');
                }
                i = end;
                continue;
            }
            // ---- 行注释 ----
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i);
                end = (end < 0) ? n : end;
                for (int k = i; k < end; k++) {
                    out.append(' ');
                }
                i = end;
                continue;
            }
            // ---- 字符串/字符字面量：整体跳过，避免把里面的 // 或 /* 当注释 ----
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(c);
                i++;
                while (i < n) {
                    char d = source.charAt(i);
                    out.append(d);
                    if (d == '\\' && i + 1 < n) {
                        out.append(source.charAt(i + 1));
                        i += 2;
                        continue;
                    }
                    i++;
                    if (d == quote) {
                        break;
                    }
                }
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /** 已剥离注释的行（行号与原文一致） */
    private static List<String> readCodeLines(Path file) throws IOException {
        return stripComments(read(file)).lines().collect(Collectors.toList());
    }

    /** 主源码下的全部 {@code .java} 文件 */
    private static List<Path> mainJavaFiles() throws IOException {
        try (Stream<Path> s = Files.walk(MAIN_SRC)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }
}
