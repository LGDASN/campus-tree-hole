package com.campus.treehole.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 学校白名单的<b>初始值</b> —— 绑定 {@code treehole.school.allowed}（见 application.yml）。
 *
 * <p><b>⭐ 本类的定位（阶段二已发生角色变化，别再按旧理解读它）</b>：
 * 它<b>不是</b>学校的事实源，也<b>不参与任何校验</b>。学校白名单的事实源是
 * {@code school} 表（第 14 张），由 {@link SchoolInitializer} 在<b>表为空时</b>
 * 把这里的配置灌进去作为首次部署的初始值；之后一切以表为准。
 *
 * <p>学校决定内容可见范围（内容围墙，FR-ACC-003），是<b>权限模型的一部分</b>，
 * 所以注册时的校验必须走 {@code SchoolService.isAllowed}（查 {@code school} 表），
 * <b>不能</b>读本类 —— 否则会出现"管理端停用了某校，但注册依然能用它"这类不一致。
 *
 * <p><b>⚠️ 历史说明</b>：阶段二早期版本用静态配置当唯一数据源，本类曾提供
 * {@code isAllowed} / {@code idOf} / {@code nameOf} 三个方法
 * （{@code GET /schools} 的 {@code id} 曾是"配置顺序 1-based 序号"）。
 * 现在 {@code GET /schools} 的 {@code id} 就是 {@code school} 表主键，
 * 那三个方法全项目已无调用者，<b>为了避免"学校校验有两个入口"的误读已删除</b>。
 * 若将来需要"用配置文件覆盖数据库"，请重新引入并同时更新《接口文档.md》3.12。
 */
@Slf4j
@Component
@ConfigurationProperties(prefix = "treehole.school")
public class SchoolConfig {

    /**
     * 学校初始值列表（<b>仅在 {@code school} 表为空时</b>被 {@link SchoolInitializer} 使用）。
     *
     * <p>默认值取 {@code seed.sql} 里演示账号所属的学校，
     * 保证"用种子账号的学校名注册"能通过校验，开箱即可联调。
     */
    private List<String> allowed = new ArrayList<>(List.of("演示大学"));

    @PostConstruct
    public void logSchools() {
        if (allowed == null || allowed.isEmpty()) {
            // 启动即告警：表为空时没有任何初始值可灌，注册页会是空下拉框。
            // 属于"配置错了不报错、但功能全废"的类型，必须显式提示。
            log.error("⚠️ treehole.school.allowed 为空，且 school 表若也是空的将无人可注册！"
                    + "请检查 application.yml 与 school 表");
        } else {
            log.info("学校初始值 {} 个（仅在 school 表为空时灌入；事实源是 school 表）：{}",
                    allowed.size(), String.join("、", allowed));
        }
    }

    public List<String> getAllowed() {
        return allowed;
    }

    public void setAllowed(List<String> allowed) {
        this.allowed = allowed;
    }
}
