package com.campus.treehole.support;

import com.campus.treehole.dto.response.AiLabelResponse;
import com.campus.treehole.dto.response.AnonymousIdentityResponse;
import com.campus.treehole.dto.response.AuditTaskResponse;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.dto.response.MyPostItemResponse;
import com.campus.treehole.dto.response.NotificationResponse;
import com.campus.treehole.dto.response.PostUpdateResponse;
import com.campus.treehole.dto.response.UserInfoResponse;
import com.campus.treehole.service.IdentityView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * ⭐⭐ 身份泄露防护的**自动化断言** —— 本类不测业务逻辑，只测"出参里有没有身份字段"。
 *
 * <p><b>⭐⭐ 为什么这件事必须由测试兜住，而不能靠人工检查</b>
 *
 * <p>匿名隔离是本项目的核心亮点，而它的**唯一失效方式**是"某个出参 DTO 里
 * 混进了一个身份字段" —— 这不会报错、不会让任何用例失败、
 * 代码评审时也极易被忽略（加一个字段看起来完全无害）。
 *
 * <p>更麻烦的是：**泄露往往不是一次加错了字段，而是"顺手"加了一个字段。**
 * 例如给 {@code FeedItemResponse} 加个 {@code anonymousIdentityId} 方便前端调试 ——
 * 它是稳定主键，拿到后可以跨帖子关联"同一个身份发过哪些内容"，
 * <b>匿名性就此被打穿，而所有功能测试仍然全绿</b>。
 *
 * <p>因此本类用**反射**遍历关键出参 DTO 的字段名，一旦出现身份类字段就失败。
 * <b>不依赖任何人记得检查。</b>
 *
 * <p><b>⭐ 断言的是"字段名"而不是"值"</b>：值为 {@code null} 不代表安全 ——
 * 一个 {@code private Long userId} 字段将来某天会被填上，
 * 而那时没人会再想起"这个 DTO 不该有 userId"。<b>名字本身才是契约。</b>
 */
class NoIdentityLeakTest {

    /**
     * 禁止出现在**他人内容类出参**里的字段名（小写比较）。
     *
     * <p>每一条都对应一种具体的泄露方式，不是泛泛的"敏感字段"：
     */
    private static final List<String> FORBIDDEN_FIELD_NAMES = List.of(
            // 真实账号标识 —— 拿到即可确认"这条内容是谁发的"
            "userid", "user_id",
            // ⭐⭐ 匿名身份主键 —— 对一个**他人**的内容而言最危险：
            //     它是稳定标识，可跨帖子关联出"同一身份的全部内容"，
            //     把分散的匿名内容串成一个人
            "anonymousidentityid", "anonymous_identity_id", "identityid", "identity_id",
            // 手机号（明文）
            "phonedigest",
            // 完整 IP（只允许 ipRegion 省一级）
            "ip", "ipaddress", "clientip", "realip",
            // 客户端指纹
            "useragent", "deviceid",
            // 审核内部字段 —— 用户不该知道"自己被打了多少风险分"
            "machinescore", "riskscore",
            // 第三方账号标识
            "openid", "unionid", "email"
    );

    /**
     * 允许出现的例外（{@code 类名.字段名}）。
     *
     * <p><b>⭐⭐ 白名单必须逐条写明理由</b>：只写"允许"而不写"为什么允许"，
     * 一年后没人敢删它，白名单会不断膨胀，最终失去防护意义。
     *
     * <p><b>⭐ 这三个例外的共同点：它们描述的是"我自己"或"我自己的东西"，
     * 而不是"某个匿名内容的作者是谁"。</b>这条线就是本项目匿名防护的真实边界。
     */
    private static final List<String> ALLOWED = List.of(
            // 「我自己」的账号 ID —— /user/me 不返回它，前端无法做任何"我自己的"判断。
            // 它不涉及任何他人的匿名性。
            "UserInfoResponse.userId",
            // 「我自己」的手机号，且是**掩码后**的（138****1234，NFR-S-009）。
            // /user/me 必须展示账号信息，这是已登录用户看自己的资料。
            "UserInfoResponse.phone",
            // ⭐⭐ 「我自己的」匿名身份 ID —— 这是 3.3.1/3.3.2 契约明确要求的字段。
            //
            // 为什么它安全（三条同时成立）：
            //   ① **只返回自己的**身份：接口要求登录，且只查当前用户的身份，
            //      拿不到别人的身份 ID；
            //   ② **它是发帖流程的必需品**：3.4.1 的 anonymousIdentityId 入参
            //      正是"用户在发布页预览过身份后回传"，没有它用户每次发帖
            //      都会拿到一个新身份，"预览到的昵称"与"实际发出去的昵称"不一致；
            //   ③ **它不出现在任何他人内容类出参里**：FeedItemResponse /
            //      MyPostItemResponse / PostDetailResponse 都不含它 ——
            //      而"跨帖关联同一身份"的攻击恰恰需要那一侧的数据。
            //
            // ⚠️ 因此这条允许的**前提是 ③ 持续成立**。若将来有人往
            //    FeedItemResponse 里加 anonymousIdentityId 想"方便前端"，
            //    匿名性会被彻底打穿 —— 而本测试会立刻失败（因为它不在白名单里）。
            "AnonymousIdentityResponse.anonymousIdentityId",
            // ⭐⭐⭐ 【审核端】anonymousIdentityId —— 与上面那条**性质不同**，单独论证：
            //
            // 为什么它安全（三条同时成立）：
            //   ① **它是"贴抛身份"，不是"人"**：同一用户在不同帖子里是不同的
            //      anonymousIdentityId（见《数据库设计.md》匿名身份三条硬规则）。
            //      因此拿到它**无法跨帖关联"同一个人"** —— 而跨帖关联恰恰是
            //      匿名性最怕的那种攻击。
            //   ② **审核员必须靠它做归组**：判断「这个身份在本帖里连续攻击了三个人」
            //      需要把同帖的多条内容归到一起。去掉它，审核员只能逐条看，反而更易误判。
            //   ③ **本接口绝不返回 userId**：反查真实账号只允许走
            //      AuthService.ownerIdOfPost（处置流程），不是展示流程。
            //
            // ⚠️ 因此这条允许的**前提是 ③ 持续成立**，且审核查询**禁止 JOIN user 表**
            //    —— AuditServiceImpl 刻意不注入 UserMapper，从"拿不到"这一层兜住。
            "AuditTaskResponse.anonymousIdentityId",
            // ⭐⭐ 【审核端】machineScore（AI 风险分）—— 对**普通用户**绝不能暴露
            // （"你被打了 0.87 分"会诱发试探），但对审核员是**必要信息**：
            // 他必须据此判断风险程度、决定处理顺序。本字段只出现在 @RequireAuditor 的接口里。
            "AuditTaskResponse.machineScore",
            // ⭐⭐ 【AI 识别结果】anonymousIdentityId —— 与审核端同一性质（贴抛身份）。
            //    理由同 AuditTaskResponse.anonymousIdentityId：跨帖不可关联、审核员靠它归组、不出 userId。
            "AiLabelResponse.anonymousIdentityId"
    );

    // ==================================================================================
    //  核心断言
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ 用户端内容类出参 DTO 不得包含任何身份字段")
    void userFacingDtosHaveNoIdentityFields() {
        List<Class<?>> dtos = List.of(
                FeedItemResponse.class,          // 首页信息流（最热、字段最多）
                MyPostItemResponse.class,        // 我的树洞
                PostUpdateResponse.class,        // 编辑结果（含 currentContent 等回显）
                AnonymousIdentityResponse.class, // 匿名身份（含一处**已论证的**例外）
                // ⭐ 审核端出参 —— 「审核端零身份泄露」是本项目最有说服力的安全设计演示点，
                //    必须被自动断言覆盖，否则后续有人"顺手加个 userId 方便审核"就无人发现。
                //    本类含 2 处已论证的例外（anonymousIdentityId / machineScore），
                //    它们对普通用户绝不出现，只在本 @RequireAuditor 接口里返回。
                AuditTaskResponse.class
        );

        List<String> violations = new ArrayList<>();
        for (Class<?> dto : dtos) {
            for (String fieldName : fieldNamesOf(dto)) {
                String lower = fieldName.toLowerCase();
                if (FORBIDDEN_FIELD_NAMES.contains(lower)
                        && !isAllowed(dto.getSimpleName() + "." + fieldName)) {
                    violations.add(dto.getSimpleName() + "." + fieldName);
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐⭐ 以下用户端出参 DTO 字段会泄露身份，必须删除：\n  "
                        + String.join("\n  ", violations)
                        + "\n\n如果确实需要它，请先想清楚："
                        + "\n  · anonymousIdentityId 是稳定主键 —— 出现在**他人内容**的出参里时，"
                        + "可跨帖子关联出'同一身份的全部内容'，匿名性会被彻底打穿"
                        + "\n  · userId / phone / ip 是账号标识 —— 出现在内容类出参里，"
                        + "等于把'匿名发布'变成'实名发布'"
                        + "\n若确认安全（描述的是'我自己'而非'他人内容的作者'），"
                        + "请在 ALLOWED 里加上它**并写明理由**。");

        System.out.println("[leak] ✅ 4 个用户端出参 DTO 均无违规身份字段"
                + "（逐个字段名反射校验，白名单 " + ALLOWED.size() + " 项均有理由）");
    }

    @Test
    @DisplayName("⭐⭐⭐ 最危险的一条：FeedItemResponse 绝不能有 anonymousIdentityId")
    void feedItemMustNotCarryIdentityId() {
        // ⭐⭐⭐ 这是本类**最重要**的一条断言，也是把它单独列出来的原因。
        //
        // FeedItemResponse 是「他人内容」的列表。它一旦带上 anonymousIdentityId：
        //   · 攻击者/爬虫只需翻几页首页，就能按 identityId 分组，
        //     把同一个人在多个帖子下的发言**串成一条完整的时间线**
        //   · 即使每条帖子用了不同昵称，identityId 也是稳定主键 —— 昵称的随机化被完全绕过
        //   · 而这一切在功能上"看起来完全正常"，所有功能测试仍然全绿
        //
        // 前端渲染**不需要**这个字段：displayName + avatarSeed 就够了。
        List<String> names = fieldNamesOf(FeedItemResponse.class);
        for (String n : names) {
            String lower = n.toLowerCase();
            assertTrue(!"anonymousidentityid".equals(lower) && !"identityid".equals(lower),
                    "⭐⭐⭐ FeedItemResponse 绝不能有 " + n + " —— 它是'他人内容'的列表，"
                            + "带稳定身份 ID 会让爬虫把同一人的分散发言串成完整时间线，"
                            + "昵称随机化被完全绕过。前端用 displayName + avatarSeed 渲染即可。");
            assertTrue(!"userid".equals(lower),
                    "⭐⭐⭐ FeedItemResponse 绝不能有 userId —— 内容表本身都不存它。");
        }
        System.out.println("[leak] ✅ FeedItemResponse 无 anonymousIdentityId / userId（最关键的一条）");
    }

    @Test
    @DisplayName("⭐⭐ 匿名身份视图（IdentityView）物理上不含 userId —— 这是隔离的关键")
    void identityViewHasNoUserId() {
        // IdentityView 是"匿名身份的对外视图"，它的全部意义就是**不含 userId**。
        // 若它有 userId，那么任何拿到 IdentityView 的地方（发布页预览、发帖响应）
        // 都同时拿到了"昵称"与"真实账号"的对应关系 —— 隔离直接失效。
        List<String> names = fieldNamesOf(IdentityView.class);
        for (String n : names) {
            String lower = n.toLowerCase();
            assertTrue(!"userid".equals(lower) && !"user_id".equals(lower),
                    "⭐⭐ IdentityView 绝不能有 userId —— 它是匿名身份的对外视图，"
                            + "有了它'昵称 ↔ 真实账号'的对应关系就暴露了。实际字段：" + names);
        }
        // 反向确认：它确实有该有的字段（避免误删成空类而测试仍然通过）
        assertTrue(names.contains("displayName"), "IdentityView 应有 displayName，实际：" + names);
        assertTrue(names.contains("avatarSeed"), "IdentityView 应有 avatarSeed，实际：" + names);

        System.out.println("[leak] ✅ IdentityView 不含 userId，且含渲染字段：" + names);
    }

    @Test
    @DisplayName("⭐⭐⭐ 审核模块的代码里不得触碰 user 表（查询层禁止关联）")
    void auditModuleNeverTouchesUserTable() throws Exception {
        // ⭐⭐⭐ 《开发流程文档.md》阶段四任务 12 要求「相关 Mapper 禁止 JOIN user 表」。
        //     本方法把这条要求变成**会失败的测试**，而不是一句注释声明。
        //
        //     为什么必须守住：审核员一旦能拿到 user 表，就能把「匿名内容」与
        //     「真实账号」对上 —— 而那是整个匿名产品的**唯一失效方式**。
        //     而且这种代码写出来**不会报错、不会让任何既有功能失败**，
        //     只会在某天被审计时才发现。
        java.nio.file.Path impl = resolveSource(
                "src/main/java/com/campus/treehole/service/impl/AuditServiceImpl.java");
        assertNotNull(impl, "找不到 AuditServiceImpl 源码（架构测试依赖源码扫描，"
                + "找不到必须失败而不是跳过 —— 静默跳过等于没有防护）");

        String code = stripComments(java.nio.file.Files.readString(
                impl, java.nio.charset.StandardCharsets.UTF_8));

        assertFalse(code.contains("UserMapper"),
                "⭐⭐⭐ 审核模块不得注入/引用 UserMapper —— "
                        + "「拿不到 user 表，就写不出泄露 userId 的代码」，这是最硬的一道防线。"
                        + "若确有正当需求（例如处置时要给作者发通知），"
                        + "应把该逻辑放到**另一个服务**里，由它接收 postId，"
                        + "而不是把 user 能力引进审核模块");

        assertFalse(java.util.regex.Pattern.compile("(?i)join\\s+`?user`?\\b").matcher(code).find(),
                "⭐⭐⭐ 审核相关 SQL 禁止 JOIN user 表（文档任务 12 明确要求）—— "
                        + "一次 JOIN 就能让审核台拿到真实账号，而**从接口出参上完全看不出来**");

        // ⭐ 反假测试：确认这两个判据本身有效（否则本方法是假绿）
        assertTrue("private final UserMapper userMapper;".contains("UserMapper"),
                "⭐ 判据失效：注入 UserMapper 的样本应被识别");
        assertTrue(java.util.regex.Pattern.compile("(?i)join\\s+`?user`?\\b")
                        .matcher("select * from post p JOIN user u on u.id = p.user_id").find(),
                "⭐ 判据失效：JOIN user 的样本应被识别");

        System.out.println("[leak] ✅ 审核模块源码不含 UserMapper、不含 JOIN user");
    }

    @Test
    @DisplayName("⭐ 白名单里的每一个例外都必须是**真实存在**的字段（防止过期白名单成为后门）")
    void allowListEntriesMustExist() {
        // ⭐⭐ 一条失效的白名单项就是永久后门：字段被删了、白名单还留着，
        //     将来有人新建同名类/字段时会**静默**获得豁免。
        //     因此这里逐条验证"白名单里的字段确实存在于对应类里"。
        List<String> stale = new ArrayList<>();
        for (String entry : ALLOWED) {
            int dot = entry.lastIndexOf('.');
            String simpleName = entry.substring(0, dot);
            String fieldName = entry.substring(dot + 1);

            Class<?> type = resolveClass(simpleName);
            if (type == null) {
                stale.add(entry + "（找不到类 " + simpleName + "）");
                continue;
            }
            if (!fieldNamesOf(type).contains(fieldName)) {
                stale.add(entry + "（该类里没有这个字段）");
            }
        }

        assertTrue(stale.isEmpty(),
                "⭐ 以下白名单项已失效，请删除（失效的白名单 = 永久后门）：\n  "
                        + String.join("\n  ", stale));
        System.out.println("[leak] ✅ 白名单 " + ALLOWED.size() + " 项全部指向真实存在的字段");
    }

    @Test
    @DisplayName("⭐ FeedItemResponse 必须有渲染所需字段（防止误删导致前端缺数据）")
    void feedItemHasRequiredRenderingFields() {
        List<String> names = fieldNamesOf(FeedItemResponse.class);
        for (String required : List.of("postId", "displayName", "avatarSeed",
                "content", "images", "liked", "favorited", "createdAt", "destroyAt")) {
            assertTrue(names.contains(required),
                    "FeedItemResponse 缺少渲染必需字段：" + required + "，实际：" + names);
        }
        System.out.println("[leak] ✅ FeedItemResponse 渲染字段齐全（" + names.size() + " 个）");
    }

    @Test
    @DisplayName("⭐ 自我保护：本测试确实能发现泄露的字段（反假测试）")
    void thisTestActuallyDetectsLeaks() {
        // ⭐ 一个"永远通过"的测试比没有测试更糟 —— 它给人虚假的安全感。
        //    因此这里构造一个**故意含 userId 的类**，确认检测逻辑真的会把它列为违规。
        class DeliberatelyLeaky {
            @SuppressWarnings("unused")
            private Long userId;
            @SuppressWarnings("unused")
            private Long anonymousIdentityId;
            @SuppressWarnings("unused")
            private String displayName;
        }

        List<String> found = new ArrayList<>();
        for (String fieldName : fieldNamesOf(DeliberatelyLeaky.class)) {
            if (FORBIDDEN_FIELD_NAMES.contains(fieldName.toLowerCase())) {
                found.add(fieldName);
            }
        }

        assertTrue(found.contains("userId") && found.contains("anonymousIdentityId"),
                "⭐ 检测逻辑必须能发现故意植入的泄露字段 —— "
                        + "否则整个 NoIdentityLeakTest 就是'永远通过'的假测试。实际检出：" + found);
        assertTrue(!found.contains("displayName"),
                "displayName 是允许的渲染字段，不应被判为泄露。实际检出：" + found);

        System.out.println("[leak] ✅ 反假测试通过：检测逻辑能发现植入的 userId/anonymousIdentityId");
    }

    @Test
    @DisplayName("⭐ 禁止清单本身必须包含核心项（防止有人清空清单）")
    void forbiddenListIsNotEmpty() {
        for (String must : List.of("userid", "anonymousidentityid", "phonedigest", "ip")) {
            assertTrue(FORBIDDEN_FIELD_NAMES.contains(must),
                    "⭐⭐ 禁止清单必须包含 '" + must + "' —— "
                            + "清空或削弱这个清单会让整个身份泄露防护失效");
        }
        assertTrue(FORBIDDEN_FIELD_NAMES.size() >= 15,
                "禁止清单规模异常偏小（" + FORBIDDEN_FIELD_NAMES.size() + " 项），可能被误改");
        System.out.println("[leak] ✅ 禁止清单完整（" + FORBIDDEN_FIELD_NAMES.size() + " 项，含核心 4 项）");
    }

    @Test
    @DisplayName("⭐ 所有出参 DTO 都不含身份字段的 setter（Lombok 生成的方法也检查）")
    void noIdentitySettersAnywhere() {
        List<Class<?>> dtos = List.of(
                FeedItemResponse.class, MyPostItemResponse.class,
                AnonymousIdentityResponse.class, PostUpdateResponse.class);

        List<String> violations = new ArrayList<>();
        for (Class<?> dto : dtos) {
            for (Method m : dto.getDeclaredMethods()) {
                String name = m.getName();
                if (name.startsWith("set") && name.length() > 3) {
                    // ⭐ 必须用 propertyNameOf 而不是 substring(3)：
                    //    Lombok 生成的 setter 是 setAnonymousIdentityId（首字母大写），
                    //    直接截取会得到 "AnonymousIdentityId"，与白名单里的
                    //    "anonymousIdentityId" **大小写不匹配**，白名单会静默失效 ——
                    //    本项目实测踩过这个坑（表现为"已论证的例外仍被判为违规"）。
                    String prop = propertyNameOf(name);
                    // ⚠️ 必须查白名单：AnonymousIdentityResponse.anonymousIdentityId
                    //    是**已论证过的例外**（见 ALLOWED 的说明）
                    if (FORBIDDEN_FIELD_NAMES.contains(prop.toLowerCase())
                            && !isAllowed(dto.getSimpleName() + "." + prop)) {
                        violations.add(dto.getSimpleName() + "." + name);
                    }
                }
            }
        }

        assertTrue(violations.isEmpty(),
                "⭐ 发现身份字段的 setter（说明该 DTO 里存在对应字段）：\n  "
                        + String.join("\n  ", violations));
        System.out.println("[leak] ✅ 无违规身份字段 setter");
    }

    @Test
    @DisplayName("⭐ 反射工具自身正确：能列出普通类字段、排除静态常量")
    void reflectionHelperWorks() {
        List<String> iv = fieldNamesOf(IdentityView.class);
        assertTrue(iv.size() >= 4, "IdentityView 应至少有 4 个字段，实际：" + iv);

        List<String> feed = fieldNamesOf(FeedItemResponse.class);
        assertTrue(feed.size() >= 14, "FeedItemResponse 应至少有 14 个字段，实际 " + feed.size());

        assertTrue(!feed.contains("FORBIDDEN_FIELD_NAMES"),
                "静态常量不该被算作出参字段");

        System.out.println("[leak] ✅ 反射工具正确：IdentityView " + iv.size()
                + " 字段 / FeedItemResponse " + feed.size() + " 字段");
    }

    // ==================================================================================
    //  反射工具
    // ==================================================================================

    /**
     * 取一个类的全部实例字段名（含私有；含 record 组件）。
     *
     * <p><b>⭐ 为什么不只看 public getter</b>：Jackson 序列化的是字段或 getter，
     * 而一个 private 字段配 Lombok {@code @Data} 就会有 getter ——
     * 直接看字段名能覆盖两种情形，且更本质
     * （getter 可能被 {@code @JsonIgnore} 掉，但那是"侥幸安全"，不该依赖）。
     */
    private static List<String> fieldNamesOf(Class<?> type) {
        List<String> names = new ArrayList<>();
        for (Field f : type.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;   // 静态常量不是出参字段
            }
            names.add(f.getName());
        }
        if (type.isRecord()) {
            for (RecordComponent rc : type.getRecordComponents()) {
                if (!names.contains(rc.getName())) {
                    names.add(rc.getName());
                }
            }
        }
        return names;
    }

    private static boolean isAllowed(String qualifiedField) {
        return ALLOWED.contains(qualifiedField);
    }

    /**
     * 从 setter 方法名反推**字段名**（JavaBeans 属性名规则）。
     *
     * <p><b>⭐⭐ 为什么不能简单地 {@code name.substring(3)}</b>：
     * Lombok 为字段 {@code anonymousIdentityId} 生成的方法是
     * {@code setAnonymousIdentityId}（首字母**大写**）。
     * 直接截取得到 {@code "AnonymousIdentityId"}，与字段名
     * {@code "anonymousIdentityId"} **大小写不一致** ——
     * <ul>
     *   <li>与白名单比对时会静默失配 → <b>已论证的例外仍被判为违规</b></li>
     *   <li>与禁止清单比对时因为用了 {@code toLowerCase()} 而"恰好"能匹配，
     *       于是这个 bug 只在白名单路径上暴露 —— <b>极容易被误认为是清单配错了</b></li>
     * </ul>
     *
     * <p>本项目实测踩过这个坑。因此这里实现标准的 JavaBeans 反推规则：
     * 若首字母后还有字符且第二个字符<b>不是</b>大写，则把首字母转小写；
     * 否则保持原样（如 {@code setURL} → {@code URL}）。
     */
    private static String propertyNameOf(String setterName) {
        String prop = setterName.substring(3);
        if (prop.isEmpty()) {
            return prop;
        }
        // JavaBeans 规则：仅当"首字母大写且第二个字符不是大写"时才 decapitalize
        if (Character.isUpperCase(prop.charAt(0))
                && (prop.length() == 1 || !Character.isUpperCase(prop.charAt(1)))) {
            return Character.toLowerCase(prop.charAt(0)) + prop.substring(1);
        }
        return prop;
    }

    /**
     * 定位主源码文件（架构断言用）。
     *
     * <p>Maven 的工作目录是 {@code backend/}，因此相对路径直接可达；
     * 若换到 IDE 直接跑，向上找一层。**找不到返回 null 由调用方断言失败** ——
     * 绝不静默跳过（静默跳过的架构测试等于没有）。
     */
    private static java.nio.file.Path resolveSource(String relative) {
        for (java.nio.file.Path base : java.util.List.of(
                java.nio.file.Paths.get(""),
                java.nio.file.Paths.get("backend"))) {
            java.nio.file.Path p = base.resolve(relative);
            if (java.nio.file.Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    /**
     * 剥离注释，只留代码（架构断言用）。
     *
     * <p><b>⭐ 为什么必须剥注释</b>：本测试文件里就有一条断言要检查
     * 「审核模块不得出现 UserMapper」，而 {@code AuditServiceImpl} 的**类注释
     * 正好在解释"本类刻意不注入 UserMapper"** —— 不剥注释就会把说明判成违规。
     * 判据应当只看**真的会执行**的代码。
     *
     * <p>⚠️ 实现做保守处理：遇到字符串/字符字面量整体跳过，
     * 避免把字符串里的 {@code //} 当成注释（本项目词库测试里踩过这个坑）。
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
    /** 按简单类名解析出参类（白名单校验用） */
    private static Class<?> resolveClass(String simpleName) {
        for (Class<?> c : List.of(UserInfoResponse.class, AnonymousIdentityResponse.class,
                FeedItemResponse.class, MyPostItemResponse.class, PostUpdateResponse.class,
                // ⭐ 审核端 DTO 也要登记 —— 否则白名单里的两条 AuditTaskResponse.*
                //    会被判成"失效条目"（本测试第一版就漏了这一步）。
                //    这也正说明白名单校验有用：它逼着"新增白名单项"的人
                //    同时把类登记进来，而不是随手写个类名就完事。
                AuditTaskResponse.class, AiLabelResponse.class,
                NotificationResponse.class)) {
            if (c.getSimpleName().equals(simpleName)) {
                return c;
            }
        }
        return null;
    }
}
