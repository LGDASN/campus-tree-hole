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
 * 应把它迁到系统参数配置（{@code GET/PUT /admin/params}，3.11.4）并加一张学校表。
 * 当前阶段静态配置足够：演示环境只有一个学校。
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
            // 启动即告警：空列表会让所有注册请求都被拒，但服务本身能启动，
            // 属于"配置错了不报错、但功能全废"的类型，必须显式提示。
            log.error("⚠️ treehole.school.allowed 为空，所有注册请求都会被拒绝！请检查 application.yml");
        } else {
            log.info("已启用学校 {} 个：{}", allowed.size(), String.join("、", allowed));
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

    public List<String> getAllowed() {
        return allowed;
    }

    public void setAllowed(List<String> allowed) {
        this.allowed = allowed;
    }
}
