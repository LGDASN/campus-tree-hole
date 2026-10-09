package com.campus.treehole.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.entity.School;
import com.campus.treehole.mapper.SchoolMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 启动时把 {@code treehole.school.allowed} 里的学校灌进 {@code school} 表。
 *
 * <p><b>⭐ 为什么需要这一步（SchoolConfig 的角色变化）</b>：
 * 学校白名单从"静态配置"改成了数据库表（管理端可增删启停）。
 * 但 {@code application.yml} 里的 {@code allowed} 列表不能直接删掉 ——
 * <ul>
 *   <li>它是<b>首次部署时的初始值</b>：全新环境起来就有一所学校可用，
 *       不需要人工先执行一条 INSERT 才能注册</li>
 *   <li>它保留了一份"配置即文档"的可见性：读 {@code application.yml} 就知道
 *       这个部署预期有哪些学校</li>
 * </ul>
 *
 * <p><b>⭐⭐ 为什么只在"表为空"时灌入，而不是每次启动都同步</b>：
 * 如果每次启动都把配置里的学校写回表，管理端在页面上<b>停用</b>某校后，
 * 重启服务会把它<b>重新启用</b>（或重新插入）—— 管理操作被静默撤销，
 * 而管理员完全不知道为什么"我明明停用了，怎么又开了"。
 *
 * <p>因此本初始化器只在表里<b>一所学校都没有</b>时才动作，之后一切以表为准。
 * 这也符合"配置是初始值、表是事实源"的定位。
 *
 * <p><b>⚠️ 与 {@code seed.sql} 的关系</b>：正常流程下 {@code seed.sql} 已经插入了
 * 「演示大学」，本初始化器不会有任何动作（幂等）。它真正生效的场景是
 * <b>执行了 schema.sql 但没执行 seed.sql</b> 的全新环境 ——
 * 那种情况下若没有它，注册页会是一个空下拉框，新用户完全无法注册。
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class SchoolInitializer implements ApplicationRunner {

    private final SchoolConfig schoolConfig;
    private final SchoolMapper schoolMapper;

    @Override
    public void run(ApplicationArguments args) {
        Long existing = schoolMapper.selectCount(new LambdaQueryWrapper<>());
        if (existing != null && existing > 0) {
            // 表里已有数据 —— 一切以表为准，绝不用配置覆盖管理端的操作
            log.info("school 表已有 {} 所学校，跳过初始值灌入（管理端的增删启停以表为准）", existing);
            return;
        }

        List<String> allowed = schoolConfig.getAllowed();
        if (allowed == null || allowed.isEmpty()) {
            log.error("⚠️ school 表为空且 treehole.school.allowed 未配置 —— "
                    + "注册页将没有可选项，新用户无法注册！");
            return;
        }

        int inserted = 0;
        for (String name : allowed) {
            if (name == null || name.isBlank()) {
                continue;   // 跳过空项（YAML 缩进写错时会产生）
            }
            School school = new School();
            school.setName(name.trim());
            school.setEnabled(1);
            try {
                schoolMapper.insert(school);
                inserted++;
            } catch (Exception e) {
                // 唯一索引冲突等：只记 warn，不让启动失败 ——
                // 学校初始值灌不进去是"功能受限"，应用起不来是"服务不可用"，后者严重得多
                log.warn("灌入初始学校失败（已跳过）：name={}, 原因={}", name, e.getMessage());
            }
        }
        log.info("school 表为空，已从 treehole.school.allowed 灌入 {} 所初始学校", inserted);
    }
}
