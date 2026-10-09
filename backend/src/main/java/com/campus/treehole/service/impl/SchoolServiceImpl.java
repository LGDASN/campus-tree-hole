package com.campus.treehole.service.impl;

import com.campus.treehole.config.SchoolConfig;
import com.campus.treehole.dto.response.SchoolResponse;
import com.campus.treehole.service.SchoolService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 学校服务实现（《接口文档.md》3.12）。
 *
 * <p><b>当前实现范围</b>：查询已启用学校列表 3.12.1（数据来自静态配置）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SchoolServiceImpl implements SchoolService {

    private final SchoolConfig schoolConfig;

    /**
     * 查询已启用学校列表 —— 对应 {@code GET /schools}（3.12.1）。
     *
     * <p><b>⭐ 为什么这里也要过滤空值</b>：配置里的列表是人工维护的，
     * 有可能出现空行或全是空格的项（YAML 写错一个缩进就会）。若不过滤，
     * 注册页的下拉框里会出现一个"空白选项"，用户选中后被
     * {@code SchoolConfig.isAllowed} 拒绝 —— <b>问题表现与原因隔得很远，很难排查</b>。
     * 在这里挡掉，问题就止步于"少一个选项"，而不会变成"注册莫名失败"。
     *
     * <p><b>id 的生成规则</b>：按配置顺序取 1-based 序号（{@link SchoolConfig#idOf}）。
     * 过滤空值后<b>序号会重新连续编号</b>，这是刻意的 ——
     * 让前端拿到的 id 是 1..N 的连续值，而不是带空洞的序号。
     */
    @Override
    public List<SchoolResponse> listEnabledSchools() {
        List<String> allowed = schoolConfig.getAllowed();
        if (allowed == null || allowed.isEmpty()) {
            // 不抛异常：注册页拿到空列表会显示"暂无可用学校"，
            // 比整个接口 500 更容易让使用者理解发生了什么（启动日志里已有 error 提示）
            log.warn("学校列表为空（treehole.school.allowed 未配置），注册页将没有可选项");
            return List.of();
        }

        List<SchoolResponse> result = new ArrayList<>(allowed.size());
        int seq = 1;
        for (String name : allowed) {
            if (name == null || name.isBlank()) {
                // 跳过空项但**不占用序号**，保证前端拿到 1..N 连续 id
                log.warn("学校列表第 {} 项为空，已跳过（请检查 application.yml 的 treehole.school.allowed）",
                        seq);
                continue;
            }
            result.add(new SchoolResponse(seq++, name.trim()));
        }

        log.debug("返回已启用学校 {} 所：{}", result.size(),
                result.stream().map(SchoolResponse::getName).toList());
        return result;
    }
}
