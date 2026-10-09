package com.campus.treehole.service.impl;

import com.campus.treehole.config.SchoolConfig;
import com.campus.treehole.dto.response.SchoolResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code SchoolServiceImpl} 的边界行为验证（《接口文档.md》3.12.1）。
 *
 * <p><b>⭐ 为什么需要这个测试：{@code SchoolApiTest} 覆盖不到这些分支</b>。
 * 接口测试跑在真实配置上（只有"演示大学"一所学校），因此
 * <b>"过滤空项""列表为空"这两段代码永远不会被执行</b>——
 * 它们是"出问题时才生效"的防御逻辑，而恰恰是这种代码最容易在重构中被删掉或写错，
 * 且不会有任何测试失败来提醒。
 *
 * <p><b>本测试直接构造 {@link SchoolConfig}（不走 Spring）</b>，
 * 因此可以自由注入"带空项的列表""空列表"等真实配置里不会出现的输入。
 * <b>不需要 Spring 上下文，也没有数据库与 Redis 依赖。</b>
 */
class SchoolServiceImplBoundaryTest {

    private SchoolServiceImpl serviceWith(List<String> allowed) {
        SchoolConfig config = new SchoolConfig();
        config.setAllowed(allowed);
        return new SchoolServiceImpl(config);
    }

    // ==================================================================================
    //  空项过滤（真实配置里不会出现，但人工维护 YAML 时很容易写出来）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 过滤 null 与空白项后 id 重新连续编号（不出现空洞）")
    void blankEntriesAreSkippedAndIdsStaySequential() {
        // 中间混入 null、空串、纯空格 —— YAML 少写一个字符就会出现这种数据
        SchoolServiceImpl service = serviceWith(Arrays.asList(
                "甲大学", null, "  ", "乙大学", "", "丙大学"));

        List<SchoolResponse> result = service.listEnabledSchools();

        assertEquals(3, result.size(), "三个有效学校应被保留，三个空项应被跳过");
        assertEquals(List.of("甲大学", "乙大学", "丙大学"),
                result.stream().map(SchoolResponse::getName).toList());

        // ⭐ 关键：id 应是 1,2,3 而不是 1,4,6
        assertEquals(List.of(1, 2, 3), result.stream().map(SchoolResponse::getId).toList(),
                "⭐ 过滤空项后 id 应重新连续编号（1..N），而不是保留原位置的带空洞序号 —— "
                        + "前端拿到 1,4,6 这类 id 会以为中间还有别的学校");

        System.out.println("[schools-unit] ✅ 空项过滤 + id 连续：6 项（3 个有效）→ id=[1,2,3]");
    }

    @Test
    @DisplayName("名称首尾空格被 trim（避免'演示大学 '与'演示大学'被当成两所）")
    void namesAreTrimmed() {
        SchoolServiceImpl service = serviceWith(List.of("  演示大学  ", "另一所大学"));

        List<SchoolResponse> result = service.listEnabledSchools();

        assertEquals("演示大学", result.get(0).getName(),
                "⭐ 名称应 trim —— 否则会出现『演示大学 』这样的选项，"
                        + "而 SchoolConfig.isAllowed 比对的是 trim 后的值，两端不一致");
        assertEquals("另一所大学", result.get(1).getName());

        System.out.println("[schools-unit] ✅ 名称 trim：'  演示大学  ' → '演示大学'");
    }

    // ==================================================================================
    //  空列表（配置缺失）
    // ==================================================================================

    @Test
    @DisplayName("⭐ 配置为空时返回空列表而不是抛异常（注册页显示'暂无可用学校'比接口 500 更好）")
    void emptyConfigReturnsEmptyList() {
        assertEquals(List.of(), serviceWith(List.of()).listEnabledSchools(), "空列表应返回空结果");
        assertEquals(List.of(), serviceWith(null).listEnabledSchools(), "null 应返回空结果");
        assertEquals(List.of(), serviceWith(new ArrayList<>()).listEnabledSchools(),
                "可变空列表应返回空结果");

        System.out.println("[schools-unit] ✅ 空/null 配置 → 返回空列表（不抛异常）");
    }

    @Test
    @DisplayName("全是空项的配置也返回空列表（不会返回一堆空白选项）")
    void allBlankConfigReturnsEmpty() {
        SchoolServiceImpl service = serviceWith(Arrays.asList(null, "", "   ", "\t"));

        List<SchoolResponse> result = service.listEnabledSchools();

        assertTrue(result.isEmpty(),
                "⭐ 全是空项时应返回空列表 —— 否则注册页下拉框会有一堆空白选项，"
                        + "用户选中后注册必然失败，而错误信息只有一句'学校不在启用列表'");

        System.out.println("[schools-unit] ✅ 全空项配置 → 返回空列表（不产生空白选项）");
    }

    // ==================================================================================
    //  正常路径与去重
    // ==================================================================================

    @Test
    @DisplayName("单项配置：id=1，名称正确")
    void singleSchool() {
        List<SchoolResponse> result = serviceWith(List.of("演示大学")).listEnabledSchools();

        assertEquals(1, result.size());
        assertEquals(1, result.get(0).getId());
        assertEquals("演示大学", result.get(0).getName());

        System.out.println("[schools-unit] ✅ 单项配置：[{id:1, name:演示大学}]");
    }

    @Test
    @DisplayName("多项配置按配置顺序返回（顺序即 id，不可打乱）")
    void orderFollowsConfiguration() {
        // ⭐ 顺序很重要：id 由顺序决定，打乱顺序会让已发出的 id 全部错位
        SchoolServiceImpl service = serviceWith(List.of("甲大学", "乙大学", "丙大学", "丁大学"));

        List<SchoolResponse> result = service.listEnabledSchools();

        assertEquals(List.of("甲大学", "乙大学", "丙大学", "丁大学"),
                result.stream().map(SchoolResponse::getName).toList(),
                "⭐ 必须保持配置顺序 —— id 是顺序派生的，排序会破坏 id 稳定性");
        assertEquals(List.of(1, 2, 3, 4), result.stream().map(SchoolResponse::getId).toList());

        System.out.println("[schools-unit] ✅ 保持配置顺序：4 所学校 → id=[1,2,3,4]");
    }
}
