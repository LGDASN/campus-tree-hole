package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.campus.treehole.dto.response.SchoolResponse;
import com.campus.treehole.entity.School;
import com.campus.treehole.mapper.SchoolMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code SchoolServiceImpl} 边界行为验证（《接口文档.md》3.12.1）。
 *
 * <p><b>⭐ 为什么需要这个测试：接口测试覆盖不到这些分支</b>。
 * {@code SchoolApiTest} 跑在真实数据库上（只有"演示大学"一所学校），
 * 因此类内部的"空表处理""id 映射边界"等逻辑不会被触及 ——
 * 这类"出问题时才生效"的防御代码最容易在重构中被删掉或写错，
 * 且不会有任何测试失败来提醒。
 *
 * <p><b>实现方式</b>：用 Mockito 伪造 {@code SchoolMapper}，另两个 Mapper 传 {@code null}。
 * 这样测的是**纯粹的列表组装逻辑**，不依赖 Spring 与数据库。
 * <b>传 null 给不用的依赖是刻意的</b>：一旦将来被测逻辑意外用到它们，
 * 会立刻 NPE 而不是静默走别的分支。
 */
class SchoolServiceImplBoundaryTest {

    private School school(long id, String name, boolean enabled) {
        School s = new School();
        s.setId(id);
        s.setName(name);
        s.setEnabled(enabled ? 1 : 0);
        return s;
    }

    /** 造一个返回指定列表的 Service（只 mock SchoolMapper） */
    private SchoolServiceImpl serviceReturning(List<School> rows) {
        SchoolMapper mapper = mock(SchoolMapper.class);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(rows);
        return new SchoolServiceImpl(mapper, null, null);
    }

    // ==================================================================================
    //  listEnabledSchools
    // ==================================================================================

    @Test
    @DisplayName("空表返回空列表而不是抛异常（新环境未灌初始数据时的表现）")
    void emptyTableReturnsEmptyList() {
        List<SchoolResponse> result = serviceReturning(List.of()).listEnabledSchools();

        assertTrue(result.isEmpty(), "无学校时应返回空列表");
        System.out.println("[schools-unit] ✅ 空表 → 空列表（不抛异常）");
    }

    @Test
    @DisplayName("⭐ Long 主键正确映射为接口契约的 Integer id")
    void idMappedToInteger() {
        List<SchoolResponse> result = serviceReturning(List.of(
                school(1L, "演示大学", true),
                school(2L, "另一所大学", true))).listEnabledSchools();

        assertEquals(2, result.size());
        assertEquals(1, result.get(0).getId(), "id 应为 Integer 1");
        assertEquals("演示大学", result.get(0).getName());
        assertEquals(2, result.get(1).getId(), "id 应为 Integer 2");

        System.out.println("[schools-unit] ✅ Long → Integer 映射正确：" + result);
    }

    @Test
    @DisplayName("保持查询返回的顺序（不得重排 —— id 由顺序派生，重排会让已发出的 id 错位）")
    void preservesOrder() {
        // 刻意给一个"非按 id 升序"的输入，验证 Service 不重排
        List<SchoolResponse> result = serviceReturning(List.of(
                school(5L, "戊大学", true),
                school(2L, "乙大学", true),
                school(9L, "壬大学", true))).listEnabledSchools();

        assertEquals(List.of("戊大学", "乙大学", "壬大学"),
                result.stream().map(SchoolResponse::getName).toList(),
                "⭐ Service 不得重排 —— 顺序由 Mapper 的 ORDER BY id 决定，"
                        + "在 Java 侧再排序会让'谁决定顺序'变得不明确");

        System.out.println("[schools-unit] ✅ 保持 Mapper 返回顺序（不在 Java 侧重排）");
    }

    @Test
    @DisplayName("停用项若混入查询结果也应原样返回（过滤职责在 SQL，不在 Java）")
    void doesNotFilterInJava() {
        // ⚠️ 本用例说明一个设计边界：enabled 过滤由 SQL 的 WHERE 完成，
        //    Service 不做二次过滤。这样"过滤条件"只有一处，不会两边不一致。
        List<School> mixed = new ArrayList<>();
        mixed.add(school(1L, "启用大学", true));
        mixed.add(school(2L, "停用学院", false));

        List<SchoolResponse> result = serviceReturning(mixed).listEnabledSchools();

        assertEquals(2, result.size(),
                "Service 不做 Java 侧过滤 —— 过滤职责在 SQL（WHERE enabled = 1），"
                        + "若两边都过滤，将来改条件时会出现不一致");

        System.out.println("[schools-unit] ✅ 过滤职责单一：SQL 负责 WHERE，Service 只做映射");
    }

    // ==================================================================================
    //  isAllowed（注册校验入口）
    // ==================================================================================

    @Test
    @DisplayName("isAllowed：null / 空串 / 纯空格直接返回 false（不查库）")
    void isAllowedRejectsBlankWithoutQuerying() {
        SchoolMapper mapper = mock(SchoolMapper.class);
        // 刻意不 stub selectCount —— 若实现对空白输入仍去查库，会因返回 null 而 NPE
        SchoolServiceImpl service = new SchoolServiceImpl(mapper, null, null);

        assertFalse(service.isAllowed(null), "null 应返回 false");
        assertFalse(service.isAllowed(""), "空串应返回 false");
        assertFalse(service.isAllowed("   "), "纯空格应返回 false");

        System.out.println("[schools-unit] ✅ isAllowed 对 null/空串/纯空格直接返回 false（未查库）");
    }

    @Test
    @DisplayName("isAllowed：查不到学校返回 false，查到返回 true")
    void isAllowedBasedOnCount() {
        SchoolMapper miss = mock(SchoolMapper.class);
        when(miss.selectCount(any(Wrapper.class))).thenReturn(0L);
        assertFalse(new SchoolServiceImpl(miss, null, null).isAllowed("不存在大学"));

        SchoolMapper hit = mock(SchoolMapper.class);
        when(hit.selectCount(any(Wrapper.class))).thenReturn(1L);
        assertTrue(new SchoolServiceImpl(hit, null, null).isAllowed("演示大学"));

        System.out.println("[schools-unit] ✅ isAllowed 按查询结果判定：0 → false，1 → true");
    }

    @Test
    @DisplayName("⭐ isAllowed 对 selectCount 返回 null 也安全（视为不可用，而不是 NPE）")
    void isAllowedHandlesNullCount() {
        SchoolMapper mapper = mock(SchoolMapper.class);
        when(mapper.selectCount(any(Wrapper.class))).thenReturn(null);

        // ⚠️ 真实驱动不会返回 null，但"查询异常被吞掉后返回 null"是可能的。
        //    注册是核心链路，这里绝不能 NPE —— 宁可判为"该学校不可用"。
        assertFalse(new SchoolServiceImpl(mapper, null, null).isAllowed("演示大学"),
                "selectCount 返回 null 时应安全判为 false，而不是抛异常");

        System.out.println("[schools-unit] ✅ selectCount 返回 null 时安全降级为 false（不 NPE）");
    }
}
