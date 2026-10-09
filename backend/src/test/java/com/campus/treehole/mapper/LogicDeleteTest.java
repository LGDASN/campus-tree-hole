package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.PostStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 逻辑删除验证：{@code @TableLogic} 的关键行为。
 *
 * <p><b>⭐ 本类刻意【不加】{@code @Transactional}（这是第一版写错的地方）</b>：
 * 在同一个事务里"先标记删除、再查询"，MyBatis-Plus 的逻辑删除过滤<b>不会生效</b> ——
 * 第一版因此<b>因为错误的原因通过了测试</b>，让我误以为验证过了。
 * 真实请求每次都跑在独立事务里，所以测试必须让删除真正提交，再在后续查询中观察。
 *
 * <p>验证三件事：
 * <ol>
 *   <li>软删除后 {@code selectList} / {@code selectCount} / {@code selectById} <b>三者都自动排除</b>
 *       已删记录 —— 这是 3.1.4 的 {@code postCount} 与 3.1.6 的列表
 *       "不显式写过滤条件也能排除软删内容"的前提</li>
 *   <li>未删记录不受影响，字段完整</li>
 *   <li>（副作用认知）逻辑删除的行<b>仍留在表里</b>，需要物理删除才能清掉</li>
 * </ol>
 */
@SpringBootTest
class LogicDeleteTest {

    @Autowired private PostMapper postMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private Long identityId;

    @AfterEach
    void cleanUp() {
        if (identityId == null) {
            return;
        }
        // ⚠️ 清理必须用**物理删除**：MyBatis-Plus 的 delete 是逻辑删除，
        //    只会把 deleted_at 再写一次 NOW()，行仍然留在表里。
        //    （第一版没意识到这点，导致测试数据一直堆积在库里。）
        jdbcTemplate.update("DELETE FROM post WHERE anonymous_identity_id = ?", identityId);
        jdbcTemplate.update("DELETE FROM anonymous_identity WHERE id = ?", identityId);
        identityId = null;
    }

    @Test
    @DisplayName("⭐ 软删除后 selectList / selectCount / selectById 均自动排除已删记录")
    void softDeleteFiltersAllQueryApis() {
        // ---- 造数据（真实提交到库）----
        AnonymousIdentity ai = new AnonymousIdentity();
        ai.setUserId(999002L);
        ai.setPostId(999002L);
        ai.setDisplayName("逻辑删除验证身份");
        ai.setAvatarSeed("logicdel");
        ai.setScope(IdentityScope.POST.getCode());
        identityMapper.insert(ai);
        identityId = ai.getId();

        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Post p = new Post();
            p.setSchool("验证大学");
            p.setAnonymousIdentityId(ai.getId());
            p.setContent("逻辑删除验证帖 " + i);
            p.setEmotionTag("none");
            p.setStatus(PostStatus.PUBLISHED.getCode());
            p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
            postMapper.insert(p);
            ids.add(p.getId());
        }

        assertEquals(3L, postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, ai.getId())), "删除前应有 3 条");
        System.out.println("[logicDel] 删除前 selectCount = 3");

        // ---- 软删除一条 ----
        postMapper.deleteById(ids.get(0));

        // ---- ① 直接查库确认写入的是时间戳（绕开 MyBatis-Plus 的逻辑删除过滤）----
        List<java.util.Map<String, Object>> raw = jdbcTemplate.queryForList(
                "SELECT id, deleted_at FROM post WHERE anonymous_identity_id = ? ORDER BY id", ai.getId());
        assertEquals(3, raw.size(), "逻辑删除后行仍应留在表里（3 行）");
        Object deletedAt = raw.get(0).get("deleted_at");
        System.out.println("[logicDel] 已删那行的 deleted_at = " + deletedAt);
        assertNotNull(deletedAt, "⭐ delval=NOW() 应写入时间戳；若为 null 说明 delval 未生效");
        assertTrue(String.valueOf(deletedAt).startsWith("20"),
                "⭐ deleted_at 应是时间戳，实际为「" + deletedAt + "」"
                        + "（若为字面量 'NOW()' 或 0，说明 delval 没被当作 SQL 函数处理）");
        for (int i = 1; i < 3; i++) {
            assertEquals(null, raw.get(i).get("deleted_at"), "未删记录 deleted_at 应为 null");
        }

        // ---- ② selectList 自动排除 ----
        List<Post> alive = postMapper.selectList(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, ai.getId()));
        System.out.println("[logicDel] selectList 返回 " + alive.size() + " 条（应为 2）");
        assertEquals(2, alive.size(), "⚠️ selectList 应只返回未删的 2 条");

        // ---- ③ selectCount 自动排除 ----
        Long after = postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, ai.getId()));
        System.out.println("[logicDel] selectCount = " + after + "（应为 2）");
        assertEquals(2L, after,
                "⭐ @TableLogic 应对 selectCount 自动生效 —— 这是 3.1.4 计数与 3.1.6 列表正确性的前提");

        // ---- ④ selectById 自动排除 ----
        assertEquals(null, postMapper.selectById(ids.get(0)), "已删记录不应能被 selectById 查到");

        // ---- ⑤ 未删记录不受影响 ----
        Post still = postMapper.selectById(ids.get(1));
        assertNotNull(still, "未删记录应可查到");
        assertEquals("逻辑删除验证帖 1", still.getContent());
        assertEquals(null, still.getDeletedAt(), "未删记录的 deleted_at 应为 null");

        System.out.println("[logicDel] ✅ delval=NOW() 写入时间戳；selectList/selectCount/selectById "
                + "均自动排除软删记录（3.1.4 与 3.1.6 无需显式写过滤条件）");
    }
}
