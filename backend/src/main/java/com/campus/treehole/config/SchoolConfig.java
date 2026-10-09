package com.campus.treehole.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 已启用学校列表 —— 绑定 {@code treehole.school.allowed}（见 application.yml）。
 *
 * <p><b>为什么需要它</b>：学校决定内容可见范围（内容围墙，FR-ACC-003），
 * 是**权限模型的一部分**而不是普通文本字段。若注册时接受任意字符串，
 * 用户填"清华大学"就能进入另一个学校的树洞 —— 围墙形同虚设。
 * 因此服务端必须校验学校在启用列表内，不能只靠前端下拉框。
 *
 * <p><b>⚠️ 阶段二用静态配置，将来如需动态管理</b>（管理员增删学校），
 * 应把它迁到一张 {@code school} 表，并由 {@code SchoolService} 承载管理逻辑。
 * <b>接口 3.12 已经规划好了这条路径</b>：{@code GET /schools} 现在返回
 * {@code [{id, name}]}（id 由本类的配置序号生成），
 * 待建表后只需把 id 换成真实主键，<b>响应结构与前端都不用改</b>。
 *
 * <p><b>⭐ 本类现在同时服务两个地方</b>：
 * <ul>
 *   <li>{@link #isAllowed} —— 注册时的学校校验（内容围墙，3.1.1）</li>
 *   <li>{@link #idOf} / {@link #nameOf} —— {@code GET /schools} 的 id 映射（3.12.1）</li>
 * </ul>
 */
@Slf4j
@Component
@ConfigurationProperties(prefix = "treehole.school")
public class SchoolConfig {

    /**
     * 已启用的学校名称列表。
     *
     * <p>默认值取 {@code seed.sql} 里演示账号所属的学校，
     * 保证"用种子账号的学校名注册"能通过校验，开箱即可联调。
     */
    private List<String> allowed = new ArrayList<>(List.of("演示大学"));

    @PostConstruct
    public void logSchools() {
        if (allowed == null || allowed.isEmpty()) {
            // 启动即告警：白名单为空会让所有注册请求都被拒，但服务本身能启动，
            // 属于"配置错了不报错、但功能全废"的类型，必须显式提示。
            log.error("⚠️ treehole.school.allowed 为空，所有注册请求都会被拒绝！请检查 application.yml");
        } else {
            log.info("已启用学校 {} 个（初始值，实际以 school 表为准）：{}",
                    allowed.size(), String.join("、", allowed));
        }
    }

    /** 学校是否在启用列表中（精确匹配，含首尾空格容错） */
    public boolean isAllowed(String school) {
        if (school == null || school.isBlank() || allowed == null) {
            return false;
        }
        String trimmed = school.trim();
        return allowed.stream().anyMatch(s -> s.equals(trimmed));
    }

    /**
     * 学校在启用列表中的**稳定序号**（1-based），即 {@code GET /schools} 返回的 {@code id}。
     *
     * <p><b>⭐ 为什么用"配置顺序序号"当 id，而不是随便生成一个</b>：
     * {@code application.yml} 是有序的，按它在列表中的位置取序号，
     * 保证<b>同一个部署下、每次调用返回的 id 都相同</b>。
     * 若用随机数或哈希，前端选中的 id 在下一次请求就对不上了 ——
     * 那会让"注册时选的学校"与服务端校验的学校不一致，而且极难排查。
     *
     * <p><b>⚠️ 序号的局限</b>：在列表<b>中间</b>插入一所学校，会让其后所有学校的 id 偏移。
     * 当前只有一所学校且由配置文件维护，影响可忽略。
     * <b>这也是接口返回对象数组而非字符串数组的价值</b> ——
     * 待 {@code school} 表建好后，把本方法换成"查主键"，<b>响应结构完全不用改</b>。
     *
     * @return 1-based 序号；学校不在列表中时返回 {@code null}
     */
    public Integer idOf(String school) {
        if (school == null || school.isBlank() || allowed == null) {
            return null;
        }
        String trimmed = school.trim();
        int idx = allowed.indexOf(trimmed);
        return idx < 0 ? null : idx + 1;
    }

    /**
     * 按序号取学校名。
     *
     * <p>与 {@link #idOf} 互逆，供"管理端按 id 操作学校"的场景使用（3.12 后续接口）。
     *
     * @return 学校名；序号越界时返回 {@code null}
     */
    public String nameOf(Integer id) {
        if (id == null || allowed == null || id < 1 || id > allowed.size()) {
            return null;
        }
        return allowed.get(id - 1);
    }

    public List<String> getAllowed() {
        return allowed;
    }

    public void setAllowed(List<String> allowed) {
        this.allowed = allowed;
    }
}
