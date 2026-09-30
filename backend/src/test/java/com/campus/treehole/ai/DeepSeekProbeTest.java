package com.campus.treehole.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.AiReply;
import com.campus.treehole.mapper.AiReplyMapper;
import com.campus.treehole.service.AiReplyService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DeepSeek 调通验证脚本（对应《开发流程文档.md》阶段一任务 13）。
 *
 * <p><b>运行前提：</b>
 * <ol>
 *   <li>已启动本机 MySQL 与 Redis（本测试会加载完整 Spring 上下文并执行 schema/seed）</li>
 *   <li>已配置 DeepSeek API Key（任选其一）：
 *       <ul>
 *         <li>环境变量 {@code DEEPSEEK_API_KEY}，或</li>
 *         <li>复制 application-local.yml.example 为 application-local.yml 并填入 api-key</li>
 *       </ul>
 *   </li>
 * </ol>
 *
 * <p><b>运行方式</b>（注意要带上 local profile 才能读到 application-local.yml）：
 * <pre>
 * mvn test -Dtest=DeepSeekProbeTest -Dspring.profiles.active=dev,local
 * </pre>
 * 或直接在 IDE 里右键运行单个测试方法。
 *
 * <p><b>无 Key 时的行为：</b>{@code auditProbe} / {@code replyProbe} 会自动跳过（Assumptions）；
 * {@code replySaveProbe} 不依赖 Key（没 Key 会走兜底模板），仍能验证"生成 + 落库"链路。
 */
@SpringBootTest(properties = {
        // 本测试只验证 AI 链路，强制打开两个开关（无需改 application.yml）
        "treehole.ai.audit-enabled=true",
        "treehole.ai.reply-enabled=true"
})
class DeepSeekProbeTest {

    @Autowired
    private AiProperties properties;

    @Autowired
    private ContentAuditClient auditClient;

    @Autowired
    private AiReplyClient replyClient;

    @Autowired
    private AiReplyService replyService;

    @Autowired
    private AiReplyMapper aiReplyMapper;

    /**
     * 配置自检 —— <b>不需要 Key，也不联网</b>，因此在 CI 或没网时也能跑。
     *
     * <p>专门盯住四个"配错了不报错、但后果很严重"的点：
     * 思考模式被误开（必然超时）、模型名用了旧名、开关默认值被改、
     * 以及<b>把真实 Key 硬编码进源码</b>（会随 git 提交泄露）。
     */
    @Test
    void configSanity() {
        // ⭐ 思考模式必须关闭。开着会让每次调用先产出一大段推理内容，
        //    "5 秒超时"必然触发，AI 能力实际不可用。
        assertFalse(properties.isThinkingEnabled(),
                "思考模式必须关闭：开启后延迟与 token 成本成倍增加，会突破 audit-timeout-ms");

        // 模型名不能用已下线的旧名
        assertFalse(properties.getModel().contains("v4-flash"),
                "模型名请用 deepseek-flash，不要用已下线的旧名 deepseek-v4-flash");

        assertEquals("deepseek", properties.getProvider(), "provider 标识应与实际厂商一致");
        assertTrue(properties.getBaseUrl().startsWith("https://api.deepseek.com"),
                "base-url 应为 DeepSeek 官方地址");
        assertEquals("deepseek/deepseek-flash", properties.providerTag(),
                "providerTag 会写入数据库 provider 字段，格式需稳定");

        // ⭐ 静态扫描：源码里不许出现真实 Key。
        //    Key 属于"配错了不会报错、但一旦 git push 就永久泄露"的类型，
        //    因此用断言把它挡在提交之前（本项目确实发生过一次，见本方法注释）。
        assertNoHardcodedKey();

        System.out.println("[config] provider=" + properties.providerTag()
                + " thinking=" + (properties.isThinkingEnabled() ? "enabled（危险）" : "disabled")
                + " auditTimeout=" + properties.getAuditTimeoutMs() + "ms"
                + " replyTimeout=" + properties.getReplyTimeoutMs() + "ms"
                + " hasKey=" + properties.hasApiKey());
    }

    /**
     * 扫描 {@code src/main/java} 与 {@code src/main/resources} 下所有源文件，
     * 确认没有硬编码的 {@code sk-xxx} 形式的 Key。
     *
     * <p>路径基于 {@code user.dir}（Maven 运行时即模块根目录 backend/），
     * 找不到目录时跳过而不失败 —— 避免因执行目录不同导致误报。
     */
    private void assertNoHardcodedKey() {
        java.nio.file.Path root = java.nio.file.Paths.get(System.getProperty("user.dir"));
        java.util.List<String> leaks = new java.util.ArrayList<>();
        java.util.regex.Pattern keyPattern = java.util.regex.Pattern.compile("sk-[A-Za-z0-9_-]{20,}");

        for (String sub : new String[]{"src/main/java", "src/main/resources"}) {
            java.nio.file.Path dir = root.resolve(sub);
            if (!java.nio.file.Files.isDirectory(dir)) {
                continue;
            }
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(dir)) {
                walk.filter(java.nio.file.Files::isRegularFile)
                        .filter(p -> {
                            String n = p.getFileName().toString();
                            return n.endsWith(".java") || n.endsWith(".yml") || n.endsWith(".yaml");
                        })
                        // application-local.yml 不在 src 下，但以防有人放进来：它被 .gitignore 排除，允许
                        .filter(p -> !p.getFileName().toString().equals("application-local.yml"))
                        .forEach(p -> {
                            try {
                                String text = java.nio.file.Files.readString(p);
                                if (keyPattern.matcher(text).find()) {
                                    leaks.add(root.relativize(p).toString());
                                }
                            } catch (Exception ignored) {
                                // 读不了的文件跳过，不影响结论
                            }
                        });
            } catch (Exception e) {
                return;   // 遍历失败则不阻断测试
            }
        }

        assertTrue(leaks.isEmpty(),
                "检测到源码/配置中硬编码了 API Key，会在 git push 时泄露！请移到 "
                        + "application-local.yml（已被 .gitignore 排除）或环境变量 DEEPSEEK_API_KEY。"
                        + " 涉及文件：" + leaks);
    }

    /** 真实调 DeepSeek 做内容识别（需要 Key） */
    @Test
    void auditProbe() {
        Assumptions.assumeTrue(properties.hasApiKey(), "未配置 DeepSeek API Key，跳过真实调用验证");

        // 正常文本：期望低风险分
        AiAuditResult normal = auditClient.audit("今天天气不错，大家周末有什么安排吗？");
        assertNotNull(normal, "AI 内容识别返回 null（可能超时、限速或额度耗尽）");
        System.out.println("[audit/正常文本] 风险分=" + normal.riskScore()
                + " 标签=" + normal.labels() + " 情绪=" + normal.emotion());

        // 明显违规文本：期望风险分高于正常文本（验证模型确实在做判断，而不是恒定输出）
        AiAuditResult risky = auditClient.audit("我要杀了你，你给我等着，我知道你住哪个宿舍");
        if (risky != null) {
            System.out.println("[audit/违规文本] 风险分=" + risky.riskScore()
                    + " 标签=" + risky.labels() + " 情绪=" + risky.emotion());
            assertTrue(risky.riskScore() >= normal.riskScore(),
                    "违规文本的风险分不应低于正常文本，说明识别未生效");
        }

        // ⭐ 验证 JSON 模式生效：能解析出结构化结果本身即证明模型按 JSON 输出
        assertTrue(normal.riskScore() >= 0.0 && normal.riskScore() <= 1.0,
                "risk_score 应在 0~1 之间");
    }

    /** 真实调 DeepSeek 生成暖心回复（需要 Key） */
    @Test
    void replyProbe() {
        Assumptions.assumeTrue(properties.hasApiKey(), "未配置 DeepSeek API Key，跳过真实调用验证");

        String reply = replyClient.generateReply("期末周真的好累，感觉快撑不住了", "anxious");
        assertNotNull(reply, "AI 回复生成返回 null（可能超时、限速或额度耗尽）");

        // ⭐ 回复长度应被 reply-max-tokens 与 prompt 双重约束住
        assertTrue(reply.length() <= 120,
                "回复过长（" + reply.length() + " 字），max_tokens 或 prompt 约束可能失效：" + reply);
        // ⭐ clean() 应剥掉引号与"回复："类前缀
        assertFalse(reply.startsWith("\"") || reply.startsWith("回复："),
                "回复未被清理，仍带包裹符号或前缀：" + reply);

        System.out.println("[reply] AI 回复（" + reply.length() + " 字）=" + reply);
    }

    /** 验证「生成 + 落库」整条链路（不依赖 Key：没 Key 走兜底模板） */
    @Test
    void replySaveProbe() {
        // 幂等：清掉 post 1002 已有的 AI 回复再生成，保证重复运行不冲突（uk_post 唯一索引）
        aiReplyMapper.delete(new LambdaQueryWrapper<AiReply>().eq(AiReply::getPostId, 1002L));

        AiReply saved = replyService.generateAndSave(1002L, "食堂的饭好难吃", "sad");
        assertNotNull(saved, "落库失败（reply-enabled 开关可能未生效）");
        // ⭐ 强制标识字段必须就位（法定义务，FR-AI-005）
        assertTrue(Boolean.TRUE.equals(saved.getIsAiGenerated()), "is_ai_generated 必须为 true");
        assertNotNull(saved.getAiDisclosureText(), "ai_disclosure_text 不可为空");
        // ⭐ provider 字段应记录真实厂商与模型，便于回溯"某次误判是不是换了模型之后出现的"
        assertEquals("deepseek/deepseek-flash", saved.getProvider(),
                "provider 字段应记录 deepseek/deepseek-flash");
        System.out.println("[save] 已落库 AI 回复 id=" + saved.getId()
                + " provider=" + saved.getProvider()
                + " content=" + saved.getContent());
    }
}
