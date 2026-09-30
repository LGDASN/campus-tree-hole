package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.AnonymousIdentity;
import com.campus.treehole.entity.Post;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.enums.PostStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 逻辑删除验证：{@code @TableLogic} 对 {@code selectCount} 是否自动生效。
 *
 * <p><b>为什么要专门验证</b>：3.1.4 的文档写了"软删除的帖子不计入 postCount"，
 * 但实现里**并没有显式加 {@code deleted_at IS NULL}** —— 依赖的是 MyBatis-Plus 的自动过滤。
 * 如果自动过滤对 {@code selectCount} 不生效，那"我的树洞"计数会包含已删除的帖子，
 * 与 3.1.6 列表的条目数对不上 —— 这正是我在文档里警告过的那个 bug。
 *
 * <p><b>结论必须实测，不能想当然。</b>
 */
@SpringBootTest
@Transactional
class LogicDeleteTest {

    @Autowired private PostMapper postMapper;
    @Autowired private AnonymousIdentityMapper identityMapper;

    @Test
    @DisplayName("⭐ selectCount 自动排除软删除记录（3.1.4 计数口径的前提）")
    void selectCountRespectsLogicDelete() {
        // 造一个身份（避免与其他测试冲突，用极大 ID）
        AnonymousIdentity ai = new AnonymousIdentity();
        ai.setUserId(999001L);
        ai.setPostId(999001L);
        ai.setDisplayName("软删探针身份");
        ai.setAvatarSeed("probe");
        ai.setScope(IdentityScope.POST.getCode());
        identityMapper.insert(ai);

        // 造 3 个帖子
        Long[] ids = new Long[3];
        for (int i = 0; i < 3; i++) {
            Post p = new Post();
            p.setSchool("探针大学");
            p.setAnonymousIdentityId(ai.getId());
            p.setContent("软删探针帖子 " + i);
            p.setEmotionTag("none");
            p.setStatus(PostStatus.PUBLISHED.getCode());
            p.setLikeCount(0); p.setCommentCount(0); p.setFavoriteCount(0); p.setReportCount(0);
            postMapper.insert(p);
            ids[i] = p.getId();
        }

        Long before = postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, ai.getId()));
        System.out.println("[logicDel] 删除前 selectCount=" + before + "（应为 3）");

        // 软删除一个
        postMapper.deleteById(ids[0]);

        Long after = postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getAnonymousIdentityId, ai.getId()));
        System.out.println("[logicDel] 软删除 1 条后 selectCount=" + after + "（若为 2 则自动过滤生效；若为 3 则未生效！）");

        assertEquals(2L, after,
                "@TableLogic 应对 selectCount 自动生效 —— 若此项失败，说明 3.1.4 的计数会把软删除的帖子算进去");

        // 清理
        postMapper.delete(new LambdaQueryWrapper<Post>().eq(Post::getAnonymousIdentityId, ai.getId()));
        identityMapper.deleteById(ai.getId());
        System.out.println("[logicDel] ✅ 结论：selectCount 会自动排除软删除记录，3.1.4 的实现无需额外加条件");
    }
}
