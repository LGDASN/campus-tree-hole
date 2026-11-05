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
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐ AI 接口抽象的**架构约束**测试 —— 《开发流程文档.md》阶段五任务 1。
 *
 * <hr>
 *
 * <h2>这条约束是什么</h2>
 *
 * <p>原文：<b>「任何业务 Service 不许直接写 HTTP 调用；用 Spring {@code RestClient} 自建封装，
 * 不引厂商 SDK」</b>。
 *
 * <p>落地形态：业务代码只依赖 {@code ai/ContentAuditClient}、{@code ai/AiReplyClient}
 * 两个<b>接口</b>；真正的 HTTP 只出现在 {@code ai/impl/} 里（{@code DeepSeekChatApi} 是唯一出口）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 为什么必须写成测试，而不是写在文档里</h2>
 *
 * <p>这条约束的价值<b>全部在"将来"</b>：
 * <ul>
 *   <li>今天是合规的 —— 业务层一处 HTTP 都没有</li>
 *   <li>但半年后想「就加一个接口调 AI，直接写三行 HTTP 更快」时，
 *       <b>没有任何东西会阻止它</b>，而且它会工作得很好、测试全绿</li>
 *   <li>直到要换厂商 / 要加降级 / 要统计调用量时才发现：
 *       调用点散落各处，<b>改一处漏三处</b></li>
 * </ul>
 * 本类把这条约束变成<b>会失败的测试</b>，让"偷懒"立刻可见。
 *
 * <p><b>⚠️ 这与项目里另外三个架构测试是同一套思路</b>：
 * {@code WordFilterSingleEntryTest}（检测只走 check()）、
 * {@code NoIdentityLeakTest}（出参不含身份）、
 * {@code auditModuleNeverTouchesUserTable}（审核不碰 user 表）。
 * <b>能被测试守住的约定才是约定，其余只是愿望。</b>
 */
class AiSingleEntryTest {

    /** 主源码根目录 */
    private static final String SRC = "src/main/java/com/campus/treehole";

    // ==================================================================================
    //  规则 ①：HTTP 手段只能出现在 ai/impl/
    // ==================================================================================

    /**
     * 允许直接使用 HTTP 客户端的目录（**白名单必须逐条写明理由**）。
     *
     * <p>只允许一个目录，而不是"允许几个类"：AI 适配层可能拆多个实现
     * （DeepSeek / 将来换别家），但<b>它们都必须待在同一个房间里</b>。
     */
    private static final Map<String, String> HTTP_ALLOWED_DIRS = new LinkedHashMap<>();

    static {
        HTTP_ALLOWED_DIRS.put("ai/impl/",
                "AI 适配层 —— 本项目唯一允许出现 HTTP 的地方。"
                        + "DeepSeekChatApi 封装了 RestClient 的全部样板（超时、鉴权、重试、降级），"
                        + "HttpContentAuditClient / HttpAiReplyClient 只负责 prompt 与解析。"
                        + "换厂商时只改这里，业务代码一行不动");
    }

    /** 一旦出现在不该出现的文件里，就说明有人绕过了抽象层 */
    private static final List<String> HTTP_MARKERS = List.of(
            "RestClient",              // Spring 6 的现代客户端（本项目选型）
            "RestTemplate",            // 旧客户端 —— 本项目不用，出现即违规
            "java.net.http.HttpClient",// JDK 11 HttpClient
            "HttpURLConnection",       // 最原始的方式
            "WebClient",               // 响应式，本项目无此依赖
            "org.apache.http",         // Apache HttpClient（未引入）
            "new URL("                 // 手写连接
    );

    @Test
    @DisplayName("⭐⭐⭐ HTTP 调用只能出现在 ai/impl/（业务层不许自己写 HTTP）")
    void httpCallsOnlyInAiImpl() throws IOException {
        List<String> violations = new ArrayList<>();

        for (Path file : mainJavaFiles()) {
            String rel = relative(file);
            if (isAllowedDir(rel)) {
                continue;
            }
            // ⚠️ 必须剥离注释：本项目很多类在 javadoc 里解释「业务层不许写 HTTP」，
            //    不剥注释会把说明判成违规（WordFilterSingleEntryTest 踩过这个坑）
            String code = stripComments(read(file));
            for (String marker : HTTP_MARKERS) {
                if (code.contains(marker)) {
                    violations.add(rel + "  ← " + marker);
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐⭐ 以下位置在 AI 适配层之外直接使用了 HTTP 客户端：\n  "
                        + String.join("\n  ", violations)
                        + "\n\n为什么不允许："
                        + "\n  · **超时与降级会散落各处** —— 本项目铁律是「AI 挂掉不阻断发帖」，"
                        + "而这条铁律靠的正是 `DeepSeekChatApi` 里统一的 5s 读超时与 null 降级。"
                        + "手写的 HTTP 往往忘了设超时，于是 AI 服务一慢，**发帖接口就卡住**"
                        + "\n  · **换厂商要改多处** —— 调用点越多，漏改的概率越接近 1"
                        + "\n  · **api-key 会出现在业务代码里** —— 一旦被日志打出或提交进仓库，就是事故"
                        + "\n\n正确做法：注入 `ContentAuditClient` 或 `AiReplyClient` 接口。"
                        + "\n若确需新增适配实现，放进 `ai/impl/` 并在本测试的白名单里登记理由");

        System.out.println("[ai] ✅ 规则①：HTTP 仅出现在 ai/impl/（扫描 " + mainJavaFiles().size() + " 个文件）");
    }

    // ==================================================================================
    //  规则 ②：业务代码只能依赖接口，不能依赖实现类
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 业务代码只能依赖 ContentAuditClient / AiReplyClient 接口")
    void businessCodeDependsOnInterfacesOnly() throws IOException {
        List<String> violations = new ArrayList<>();

        for (Path file : mainJavaFiles()) {
            String rel = relative(file);
            if (rel.startsWith("ai/")) {
                continue;   // 适配层内部互相引用是合理的
            }
            String code = stripComments(read(file));

            // ⭐ 实现类与共享 HTTP 封装都不许被业务层直接引用
            for (String impl : List.of("DeepSeekChatApi", "HttpContentAuditClient", "HttpAiReplyClient")) {
                if (code.contains(impl)) {
                    violations.add(rel + "  ← " + impl);
                }
            }
            // ⭐ 也不许 import ai.impl 包下任何东西
            if (code.contains("ai.impl.")) {
                violations.add(rel + "  ← import ai.impl.*");
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐ 业务代码只能依赖 `ai/ContentAuditClient` / `ai/AiReplyClient` 两个**接口**，"
                        + "不得直接引用实现类或共享 HTTP 封装：\n  "
                        + String.join("\n  ", violations)
                        + "\n\n为什么：接口的存在意义就是「调用方不知道具体厂商」。"
                        + "\n若业务层引用了 `DeepSeekChatApi`，就等于把 DeepSeek 的返回格式、"
                        + "超时语义、降级方式全部耦合进业务逻辑 —— 换厂商时要改业务代码，"
                        + "**而接口抽象就白做了**");

        System.out.println("[ai] ✅ 规则②：业务层未引用任何 AI 实现类");
    }

    // ==================================================================================
    //  规则 ③：不引厂商 SDK
    // ==================================================================================

    /** 厂商 SDK 的特征串（本项目选择 REST 直连，不引任何厂商 SDK） */
    private static final List<String> VENDOR_SDK_MARKERS = List.of(
            "aliyun-sdk", "aliyun-java-sdk", "green20220302",      // 阿里云内容安全
            "tencentcloud-sdk", "tencentcloudapi",                  // 腾讯天御
            "com.azure", "azure-ai",                                // Azure
            "baidu-aip", "com.baidu.aip",                            // 百度
            "aws-java-sdk", "software.amazon.awssdk",                // AWS
            "openai-java", "com.theokanning", "langchain4j",         // 第三方大模型 SDK
            "dashscope"                                              // 阿里通义
    );

    @Test
    @DisplayName("⭐⭐ pom 未引入任何厂商 AI SDK（用 RestClient 自建封装）")
    void noVendorSdkInPom() throws IOException {
        Path pom = resolvePom();
        assertNotNull(pom, "找不到 pom.xml —— 架构测试找不到构建文件必须失败而不是跳过");
        String text = Files.readString(pom, StandardCharsets.UTF_8).toLowerCase();

        List<String> found = new ArrayList<>();
        for (String marker : VENDOR_SDK_MARKERS) {
            if (text.contains(marker.toLowerCase())) {
                found.add(marker);
            }
        }

        assertTrue(found.isEmpty(),
                "⭐⭐ 本项目**不引厂商 AI SDK**，只依赖 spring-web 的 RestClient 自建封装。"
                        + "检测到：\n  " + String.join("\n  ", found)
                        + "\n\n为什么："
                        + "\n  · 厂商 SDK 往往带一大坨传递依赖，与 Spring Boot 的版本管理容易冲突"
                        + "\n  · SDK 的异常体系与重试策略各成一套，**统一降级反而更难做**"
                        + "\n  · 本项目只用到「发一个 POST、拿一段 JSON」这一个动作，"
                        + "**为它引一整套 SDK 不划算**");

        System.out.println("[ai] ✅ 规则③：pom 无厂商 AI SDK（共检查 " + VENDOR_SDK_MARKERS.size() + " 个特征串）");
    }

    // ==================================================================================
    //  规则 ④：抽象层必须是纯接口（不能泄漏实现细节）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 两个 Client 接口必须是纯抽象：不 import Spring / Jackson / HTTP 类型")
    void clientInterfacesStayPure() throws IOException {
        List<String> violations = new ArrayList<>();

        for (String name : List.of("ContentAuditClient", "AiReplyClient")) {
            Path file = Paths.get(SRC, "ai", name + ".java");
            assertTrue(Files.isRegularFile(file), "找不到接口文件：" + file);
            String code = stripComments(read(file));

            for (String forbidden : List.of("org.springframework", "com.fasterxml",
                    "org.apache.http", "java.net", "RestClient", "JsonNode")) {
                if (code.contains(forbidden)) {
                    violations.add(name + ".java  ← " + forbidden);
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐ AI 抽象层的接口**不能泄漏实现细节**：\n  "
                        + String.join("\n  ", violations)
                        + "\n\n为什么：若接口参数/返回值里出现 `JsonNode`、`RestClient`、"
                        + "厂商 DTO，那么「换实现」就等于「改所有调用方」—— 抽象失去意义。"
                        + "\n正确形态：接口只收发本项目自己的领域对象"
                        + "（`AiAuditResult` / `String`），厂商格式被关在 `ai/impl/` 里");

        System.out.println("[ai] ✅ 规则④：两个 Client 接口为纯抽象");
    }

    // ==================================================================================
    //  规则 ⑤：降级所需配置必须存在
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ AiProperties 必须有开关与超时字段（降级矩阵的前提）")
    void aiPropertiesHaveDegradeControls() throws Exception {
        Class<?> props = Class.forName("com.campus.treehole.ai.AiProperties");

        // ---- 开关：关闭后完全不调用 AI ----
        assertHasField(props, "auditEnabled",
                "`auditEnabled` 是「AI 全局开关关闭 → 完全不调用 AI」这条降级路径的入口。"
                        + "**答辩现场断网/额度耗尽时，靠它保证系统完全正常**");
        assertHasField(props, "replyEnabled",
                "`replyEnabled` 单独控制暖心回复 —— 识别与回复的额度消耗不同，"
                        + "可能只想开一个");

        // ---- 超时：AI 慢不能拖住发帖 ----
        assertHasField(props, "auditTimeoutMs",
                "`auditTimeoutMs` 必须有：**没有超时的 AI 调用等于把发帖接口的响应时间"
                        + "交给一个外部服务**。文档要求识别超时 5s");
        assertHasField(props, "replyTimeoutMs",
                "`replyTimeoutMs` 必须有（回复可以比识别宽松，但必须有上限）");

        // ---- 阈值：风险分转人工的判据 ----
        assertHasField(props, "auditThreshold",
                "`auditThreshold` 是「风险分 ≥ 阈值则补建审核任务」的判据");

        // ---- 默认值必须落在文档给的范围内 ----
        Object instance = props.getDeclaredConstructor().newInstance();
        int auditTimeout = (int) invoke(props, instance, "getAuditTimeoutMs");
        assertEquals(5000, auditTimeout,
                "⭐⭐ 识别超时默认应为 5000ms（文档 5.7 降级矩阵：超过 5s 视为超时）。"
                        + "若默认值被改大，AI 服务变慢时**发帖会被拖住**而没人察觉");

        System.out.println("[ai] ✅ 规则⑤：AiProperties 降级开关/超时/阈值齐全");
    }

    // ==================================================================================
    //  反假测试：确认每条判据本身有效（否则测试是假绿）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 反假测试：判据本身必须能识别违规样本")
    void detectorsActuallyWork() {
        // ① HTTP 判据
        String sampleHttp = "public class Bad { RestClient c = RestClient.create(); }";
        boolean hit = false;
        for (String m : HTTP_MARKERS) {
            if (sampleHttp.contains(m)) {
                hit = true;
                break;
            }
        }
        assertTrue(hit, "⭐ 判据失效：含 RestClient 的样本应被识别");

        // ② 实现类判据
        assertTrue("import com.campus.treehole.ai.impl.DeepSeekChatApi;".contains("DeepSeekChatApi"),
                "⭐ 判据失效：引用 DeepSeekChatApi 的样本应被识别");
        assertTrue("import com.campus.treehole.ai.impl.DeepSeekChatApi;".contains("ai.impl."),
                "⭐ 判据失效：import ai.impl.* 的样本应被识别");

        // ③ 厂商 SDK 判据
        String samplePom = "<dependency><groupId>com.aliyun</groupId>"
                + "<artifactId>aliyun-java-sdk-core</artifactId></dependency>".toLowerCase();
        boolean pomHit = false;
        for (String m : VENDOR_SDK_MARKERS) {
            if (samplePom.contains(m.toLowerCase())) {
                pomHit = true;
                break;
            }
        }
        assertTrue(pomHit, "⭐ 判据失效：含阿里云 SDK 的 pom 样本应被识别");

        // ④ 注释剥离判据（否则"注释里的 RestClient"会被误判为违规）
        String withComment = "// 业务层不许用 RestClient\npublic class Ok {}";
        assertFalse(stripComments(withComment).contains("RestClient"),
                "⭐ 判据失效：注释里的 RestClient 应被剥离 —— "
                        + "否则本项目所有解释这条规则的 javadoc 都会让测试变红");

        System.out.println("[ai] ✅ 反假测试：四条判据均能识别违规样本");
    }

    // ==================================================================================
    //  工具方法
    // ==================================================================================

    private static boolean isAllowedDir(String rel) {
        for (String dir : HTTP_ALLOWED_DIRS.keySet()) {
            if (rel.startsWith(dir)) {
                return true;
            }
        }
        return false;
    }

    private static List<Path> mainJavaFiles() throws IOException {
        Path root = Paths.get(SRC);
        assertTrue(Files.isDirectory(root), "找不到主源码目录：" + root.toAbsolutePath()
                + "（架构测试依赖源码扫描，找不到必须失败 —— 静默跳过等于没有防护）");
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .sorted()
                    .toList();
        }
    }

    private static String relative(Path file) {
        return Paths.get(SRC).relativize(file).toString().replace('\\', '/');
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /** 定位 pom.xml（兼容 Maven 在 backend/ 下运行与 IDE 直接运行） */
    private static Path resolvePom() {
        for (Path base : List.of(Paths.get(""), Paths.get("backend"))) {
            Path p = base.resolve("pom.xml");
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    private static void assertHasField(Class<?> type, String name, String why) throws Exception {
        boolean exists = false;
        for (var f : type.getDeclaredFields()) {
            if (f.getName().equals(name)) {
                exists = true;
                break;
            }
        }
        assertTrue(exists, "⭐⭐ AiProperties 缺少字段 `" + name + "`：" + why);
    }

    private static Object invoke(Class<?> type, Object instance, String getter) throws Exception {
        return type.getMethod(getter).invoke(instance);
    }

    private static void assertEquals(int expected, int actual, String message) {
        assertTrue(expected == actual, message + "（期望 " + expected + "，实际 " + actual + "）");
    }

    /**
     * 剥离注释，只留代码。
     *
     * <p><b>⭐ 为什么必须剥</b>：本项目大量类在 javadoc 里解释
     * 「业务层不许写 HTTP」「不要用 RestTemplate」这类规则 ——
     * 不剥注释，<b>写文档的人反而会让测试变红</b>。
     * （`WordFilterSingleEntryTest` 与 `NoIdentityLeakTest` 都踩过这个坑。）
     *
     * <p>⚠️ 实现做保守处理：字符串/字符字面量整体跳过，
     * 避免把字符串里的 {@code //} 当成注释。
     */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = (end < 0) ? n : end + 2;
                for (int k = i; k < end; k++) {
                    out.append(source.charAt(k) == '\n' ? '\n' : ' ');
                }
                i = end;
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i);
                end = (end < 0) ? n : end;
                for (int k = i; k < end; k++) {
                    out.append(' ');
                }
                i = end;
                continue;
            }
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
}
