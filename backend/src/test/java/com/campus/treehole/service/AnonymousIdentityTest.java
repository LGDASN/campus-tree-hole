package com.campus.treehole.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.util.NicknameGenerator;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.PostStatus;
import com.campus.treehole.mapper.AnonymousIdentityMapper;
import com.campus.treehole.mapper.PostMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ⭐⭐ 匿名身份三条硬规则验证 —— {@code AuthService.getOrCreateIdentity}
 * （《开发流程文档.md》阶段二"匿名身份三条硬规则"）。
 *
 * <p><b>本测试覆盖项目最关键的安全属性</b>，对应验收项：
 * <ul>
 *   <li>{@code T-ANON-001}：同一帖子内同一用户昵称稳定</li>
 *   <li>{@code T-ANON-002}：跨 20 个帖子昵称互不相同</li>
 *   <li>{@code T-ANON-003}：同贴 50 人无重名</li>
 *   <li>{@code T-ANON-004}：昵称词表不含姓名、学号、班级、楼栋、性别词</li>
 * </ul>
 *
 * <p><b>⭐ 为什么用 Service 层测试而不是打 HTTP 接口</b>：
 * 三条规则需要"50 个用户在同一帖子下评论"这类批量场景，
 * 以及"同一用户跨 20 个帖子"的交叉验证 —— 走 HTTP 要造 50 个账号并登录 50 次，
 * 而规则本身与 HTTP 层无关。<b>测试层次要匹配被测逻辑的层次。</b>
 * （HTTP 层的鉴权与响应结构由 {@code AnonymousApiTest} 单独覆盖。）
 */
@SpringBootTest
class AnonymousIdentityTest {

    @Autowired private AuthService authService;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private PostMapper postMapper;
    @Autowired private JdbcTemplate jdbcTemplate;

    /** 测试用 userId 基址（避开 seed 的 1/2/3） */
    private static final Long USER_BASE = 9_100_000L;

    private final List<Long> postIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long pid : postIds) {
            jdbcTemplate.update("DELETE FROM anonymous_identity WHERE post_id = ?", pid);
            jdbcTemplate.update("DELETE FROM post WHERE id = ?", pid);
        }
        postIds.clear();
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /** 造一个真实帖子（getOrCreateIdentity 会校验帖子存在） */
    private Long newPost() {
        Post p = new Post();
        p.setSchool("演示大学");
        // 帖子实体要求 anonymous_identity_id 非空。这里借用一个已有身份做占位 ——
        // 被测逻辑不看这个字段（它只查 (post_id, user_id)），因此占位不影响结论。
        p.setAnonymousIdentityId(1L);
        p.setContent("匿名身份测试帖");
        p.setEmotionTag("none");
        p.setStatus(PostStatus.PUBLISHED.getCode());
        p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
        postMapper.insert(p);
        postIds.add(p.getId());
        return p.getId();
    }

    private Long uid(int n) {
        return USER_BASE + n;
    }

    // ==================================================================================
    //  ⭐ 规则 ①：贴内稳定
    // ==================================================================================

    @Test
    @DisplayName("⭐ T-ANON-001 规则①：同一帖子内同一用户昵称稳定（复用同一身份）")
    void rule1StableWithinPost() {
        Long postId = newPost();
        Long userId = uid(1);

        IdentityView first = authService.getOrCreateIdentity(postId, userId);
        assertNotNull(first.getId(), "首次应落库并返回 ID");
        assertTrue(first.isPersisted());

        for (int i = 2; i <= 6; i++) {
            IdentityView again = authService.getOrCreateIdentity(postId, userId);
            assertEquals(first.getId(), again.getId(),
                    "第 " + i + " 次调用应复用同一身份 ID（规则①：贴内稳定）");
            assertEquals(first.getDisplayName(), again.getDisplayName(),
                    "第 " + i + " 次调用昵称必须完全相同");
            assertEquals(first.getAvatarSeed(), again.getAvatarSeed(), "头像种子也应稳定");
        }

        Long cnt = identityMapper.selectCount(new LambdaQueryWrapper<AnonymousIdentity>()
                .eq(AnonymousIdentity::getPostId, postId)
                .eq(AnonymousIdentity::getUserId, userId));
        assertEquals(1L, cnt, "⭐ 反复调用不得产生重复身份记录（库中应有且仅有 1 条）");

        System.out.println("[anon] ✅ 规则① 贴内稳定：同贴 6 次调用 → 同一身份 id=" + first.getId()
                + " name=" + first.getDisplayName() + "，库中 1 条");
    }

    @Test
    @DisplayName("⭐ 规则①：不同用户在同一帖子下拿到不同身份")
    void rule1DifferentUsersDifferentIdentities() {
        Long postId = newPost();

        IdentityView a = authService.getOrCreateIdentity(postId, uid(2));
        IdentityView b = authService.getOrCreateIdentity(postId, uid(3));

        assertNotEquals(a.getId(), b.getId(), "不同用户应是不同身份");
        assertNotEquals(a.getDisplayName(), b.getDisplayName(),
                "同一帖子内两个用户不应拿到同一昵称（规则③兜底）");

        System.out.println("[anon] ✅ 同贴不同用户身份独立："
                + a.getDisplayName() + " / " + b.getDisplayName());
    }

    // ==================================================================================
    //  ⭐⭐ 规则 ②：跨贴重随机（最关键的安全属性）
    // ==================================================================================

    @Test
    @DisplayName("⭐⭐ T-ANON-002 规则②：同一用户跨 20 个帖子昵称互不相同")
    void rule2RerandomizeAcrossPosts() {
        Long userId = uid(4);
        Set<String> names = new HashSet<>();
        Set<Long> identityIds = new HashSet<>();
        List<String> collected = new ArrayList<>();

        int n = 20;
        for (int i = 0; i < n; i++) {
            Long postId = newPost();
            IdentityView v = authService.getOrCreateIdentity(postId, userId);
            names.add(v.getDisplayName());
            identityIds.add(v.getId());
            collected.add(v.getDisplayName());
        }

        // ⭐ 这条断言是整个匿名设计的地基
        assertEquals(n, names.size(),
                "⭐⭐ 跨 " + n + " 个帖子应得到 " + n + " 个互不相同的昵称，实际只有 " + names.size()
                        + " 个：若此处失败，说明同一用户跨贴复用了昵称 —— "
                        + "搜索昵称即可聚合其全部发言，等于实名");
        assertEquals(n, identityIds.size(), "每个帖子都应是独立身份记录");

        System.out.println("[anon] ✅ 规则② 跨贴重随机：20 个帖子 → " + names.size()
                + " 个不同昵称，示例 " + collected.subList(0, 5));
    }

    @Test
    @DisplayName("⭐⭐ 规则②：跨贴身份 ID 也不同（不只是昵称不同）")
    void rule2IdentityIdsAlsoDiffer() {
        Long userId = uid(5);
        Long p1 = newPost();
        Long p2 = newPost();

        IdentityView v1 = authService.getOrCreateIdentity(p1, userId);
        IdentityView v2 = authService.getOrCreateIdentity(p2, userId);

        assertNotEquals(v1.getId(), v2.getId(),
                "⭐ 跨贴必须是两条独立身份记录；若 ID 相同，说明身份按 user 复用了 —— "
                        + "那会让任何人通过 identityId 串联一个人的全部发言");

        System.out.println("[anon] ✅ 跨贴身份 ID 独立：" + v1.getId() + " / " + v2.getId());
    }

    // ==================================================================================
    //  ⭐ 规则 ③：贴内不撞名
    // ==================================================================================

    @Test
    @DisplayName("⭐ T-ANON-003 规则③：同一帖子 50 人无重名")
    void rule3NoDuplicateNamesInPost() {
        Long postId = newPost();
        Set<String> names = new HashSet<>();

        int n = 50;
        for (int i = 0; i < n; i++) {
            IdentityView v = authService.getOrCreateIdentity(postId, uid(100 + i));
            assertTrue(names.add(v.getDisplayName()),
                    "⭐ 第 " + (i + 1) + " 个用户的昵称「" + v.getDisplayName()
                            + "」与前面重复了（重名会让读者误以为是同一人）");
        }

        assertEquals(n, names.size(), "50 人应有 50 个不同昵称");
        Long dbNames = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT display_name) FROM anonymous_identity WHERE post_id = ?",
                Long.class, postId);
        assertEquals((long) n, dbNames, "数据库内同贴昵称也应互不相同");

        System.out.println("[anon] ✅ 规则③ 贴内不撞名：同贴 50 人 → " + names.size() + " 个唯一昵称");
    }

    @Test
    @DisplayName("⭐ 规则③：昵称长度不超 display_name 列上限（32）")
    void rule3NameFitsColumn() {
        Long postId = newPost();
        List<Integer> lengths = new ArrayList<>();

        for (int i = 0; i < 30; i++) {
            IdentityView v = authService.getOrCreateIdentity(postId, uid(200 + i));
            int len = v.getDisplayName().length();
            lengths.add(len);
            assertTrue(len <= 32,
                    "昵称「" + v.getDisplayName() + "」长度 " + len + " 超过 display_name 列上限 32");
        }

        int max = lengths.stream().mapToInt(Integer::intValue).max().orElse(0);
        System.out.println("[anon] ✅ 昵称长度合规：30 条中最大 " + max + " 字符（列上限 32）");
    }

    // ==================================================================================
    //  ⭐ T-ANON-004：词表内容合规
    // ==================================================================================

    @Test
    @DisplayName("⭐ T-ANON-004 词表合规：不含姓名/学号/班级/楼栋/性别词，规模 40×30×60")
    void rule4WordTableCompliant() {
        int[] sizes = NicknameGenerator.wordTableSizes();
        assertEquals(40, sizes[0], "前缀词表应为 40 项");
        assertEquals(30, sizes[1], "修饰词表应为 30 项");
        assertEquals(60, sizes[2], "名词词表应为 60 项");
        assertEquals(72_000, NicknameGenerator.combinationSpace(), "组合空间应为 72,000");

        String[][] tables = NicknameGenerator.allWords();
        String[] forbidden = {
                // 身份信息类（FR-ANON-004 明确禁止）
                "学号", "班级", "楼栋", "宿舍楼", "院系", "专业", "年级", "姓名",
                // 性别/称呼类
                "男", "女", "哥", "姐", "妹", "弟", "叔", "姨",
                // 负面/风险意象类（本项目面向可能有情绪困扰的学生）
                "死", "自杀", "癌", "血", "暴", "杀", "疯", "傻", "蠢", "丑"
        };

        for (String[] table : tables) {
            for (String word : table) {
                assertNotNull(word, "词表不应有 null 项");
                assertFalse(word.isBlank(), "词表不应有空项");
                for (String bad : forbidden) {
                    assertFalse(word.contains(bad),
                            "⭐ 词表含禁用词「" + bad + "」：词条「" + word + "」（T-ANON-004）");
                }
            }
        }

        System.out.println("[anon] ✅ T-ANON-004 词表合规：40×30×60 = 72,000，全量扫描 "
                + (sizes[0] + sizes[1] + sizes[2]) + " 条无禁用词");
    }

    @Test
    @DisplayName("词表随机性：1000 次生成覆盖大量组合，格式恒为「X的YZ」")
    void wordTableRandomness() {
        Set<String> generated = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String name = NicknameGenerator.randomNickname();
            generated.add(name);
            assertTrue(name.contains("的"), "昵称格式应为「[前缀]的[修饰][本体]」，实际：" + name);
            assertEquals(1, name.chars().filter(c -> c == '的').count(),
                    "昵称应只含一个「的」字，实际：" + name);
            assertTrue(name.length() >= 4 && name.length() <= 12,
                    "昵称长度应在 4-12 之间，实际 " + name.length() + "：" + name);
        }
        assertTrue(generated.size() > 900,
                "1000 次生成应覆盖大量不同组合，实际只有 " + generated.size() + " 种（随机性可能有问题）");

        System.out.println("[anon] ✅ 随机性：1000 次生成 " + generated.size() + " 种不同昵称，格式均为「X的YZ」");
    }

    @Test
    @DisplayName("头像种子生成：非空、长度合规、两次生成不同")
    void avatarSeedGenerated() {
        String s1 = NicknameGenerator.randomAvatarSeed("橘猫");
        String s2 = NicknameGenerator.randomAvatarSeed("橘猫");

        assertNotNull(s1);
        assertFalse(s1.isBlank());
        assertTrue(s1.length() <= 64, "avatar_seed 列上限 64，实际 " + s1.length());
        assertNotEquals(s1, s2, "两次生成应不同（含随机后缀）");

        System.out.println("[anon] ✅ 头像种子：" + s1 + " / " + s2 + "（同一昵称两次不同）");
    }

    // ==================================================================================
    //  候选身份不落库（发布前预览）
    // ==================================================================================

    @Test
    @DisplayName("⭐ postId 为 null（发布前预览）返回候选身份且不落库")
    void previewCandidateNotPersisted() {
        long before = identityMapper.selectCount(null);

        IdentityView c1 = authService.getOrCreateIdentity(null, uid(9));
        IdentityView c2 = authService.getOrCreateIdentity(null, uid(9));

        assertNull(c1.getId(), "候选身份不应有 ID（未落库）");
        assertFalse(c1.isPersisted(), "isPersisted 应为 false");
        assertNotNull(c1.getDisplayName(), "候选身份必须有昵称");

        long after = identityMapper.selectCount(null);
        assertEquals(before, after,
                "⭐ 发布前预览不得写入数据库 —— 否则用户反复预览会产生大量垃圾身份记录");

        assertNotEquals(c1.getDisplayName(), c2.getDisplayName(), "两次预览应得到不同候选昵称");

        System.out.println("[anon] ✅ 候选身份不落库：库中身份数 " + before + " → " + after
                + "（不变）；两次预览：" + c1.getDisplayName() + " / " + c2.getDisplayName());
    }

    // ==================================================================================
    //  其他规则
    // ==================================================================================

    @Test
    @DisplayName("⭐ 返回的 IdentityView 物理上不含 userId（匿名承诺的最后一环）")
    void identityViewHasNoUserIdField() {
        for (Method m : IdentityView.class.getMethods()) {
            String n = m.getName().toLowerCase();
            assertFalse(n.contains("userid") || n.contains("user_id"),
                    "⭐ IdentityView 不得暴露 userId 相关方法：「" + m.getName() + "」—— "
                            + "只要响应里有真实用户 ID，任何看到响应的人都能把匿名昵称与真人对应起来");
        }
        for (Method m : IdentityView.class.getMethods()) {
            assertFalse(m.getName().toLowerCase().contains("postid"),
                    "IdentityView 不必暴露 postId：「" + m.getName() + "」");
        }
        System.out.println("[anon] ✅ IdentityView 无 userId/postId getter（反射检查通过）");
    }

    @Test
    @DisplayName("帖子不存在时抛 10004（不为幽灵帖子造身份）")
    void nonexistentPostRejected() {
        try {
            authService.getOrCreateIdentity(999_999_999L, uid(10));
            throw new AssertionError("帖子不存在时应抛 BizException");
        } catch (com.campus.treehole.common.exception.BizException e) {
            assertEquals(com.campus.treehole.common.exception.ErrorCode.NOT_FOUND, e.getErrorCode(),
                    "应返回 10004（内容不存在）");
            System.out.println("[anon] ✅ 帖子不存在 → " + e.getErrorCode().getCode()
                    + "（" + e.getMessage() + "）");
        }
    }

    @Test
    @DisplayName("贴抛身份的 expireAt 为 null；scope 为 post")
    void postScopeHasNoExpireAt() {
        Long postId = newPost();
        IdentityView v = authService.getOrCreateIdentity(postId, uid(11));

        assertEquals(IdentityScope.POST.getCode(), v.getScope(), "默认应为贴抛");
        assertNull(v.getExpireAt(), "贴抛身份随帖子生命周期，不应有独立失效时间");

        System.out.println("[anon] ✅ 贴抛身份 scope=post, expireAt=null");
    }

    @Test
    @DisplayName("⭐ 幂等：同一用户在同一帖子连续调用 10 次只产生 1 个身份")
    void idempotentUnderRepeatedCalls() {
        Long postId = newPost();
        Long userId = uid(12);

        Set<Long> ids = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            ids.add(authService.getOrCreateIdentity(postId, userId).getId());
        }
        assertEquals(1, ids.size(), "⭐ 10 次调用只应产生 1 个身份（规则①必须严格成立）");

        Long dbCnt = identityMapper.selectCount(new LambdaQueryWrapper<AnonymousIdentity>()
                .eq(AnonymousIdentity::getPostId, postId)
                .eq(AnonymousIdentity::getUserId, userId));
        assertEquals(1L, dbCnt, "库中应只有 1 条身份记录");

        System.out.println("[anon] ✅ 幂等：10 次调用 → 1 个身份，库中 1 条");
    }
}
