package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.UserMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code UserSanctionServiceImpl} 的「管理员账号保护」验证（《接口文档.md》3.8.3 / 3.11.2 / 4.4）。
 *
 * <p><b>⭐ 为什么需要这个测试：接口测试覆盖不到这条路径</b>。
 * {@code AdminUserStatusApiTest} 验证的是<b>管理端</b>那道保护
 * （{@code AdminServiceImpl#updateUserStatus}）；而审核处置走的是
 * {@code mute / banPermanently / limit}，此前<b>完全没有</b>角色校验 ——
 * 意味着"管理员发过内容 → 被举报 → 审核员处置时选 ban"可以把管理员永久封掉。
 * 这条路径只有用 Mockito 才能稳定构造（真实库里的演示管理员不会去发违规内容）。
 *
 * <p><b>实现方式</b>：伪造 {@code UserMapper}，不依赖 Spring 与数据库。
 * 断言分两层：① 抛 {@code 10003}；② <b>一次 UPDATE 都没发出</b>。
 * 后者才是真正防住的关键 —— 只抛异常但已经写库，等于没防。
 */
class UserSanctionServiceImplBoundaryTest {

    private static final long TARGET_ID = 9L;

    /**
     * ⚠️ 必须在任何 Wrapper 之前初始化 MyBatis-Plus 的实体元数据。
     *
     * <p>被测代码用的是 {@code LambdaUpdateWrapper/QueryWrapper}，其中的 lambda 列名解析依赖
     * {@code TableInfoHelper} 的缓存；而该缓存平时由 Spring + MyBatis 启动时填充。
     * 纯 Mockito 单测没有容器，不初始化就会抛
     * {@code can not find lambda cache for this entity} ——
     * <b>这是"测不了"的常见原因，不是产品缺陷</b>。
     */
    @BeforeAll
    static void initMybatisPlusMetadata() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, User.class);
    }

    /** 供断言使用的 Mapper 替身（每次 {@code serviceFor} 重新构造） */
    private UserMapper mapper;

    /** 造一个只带 id/role 的用户行（与 assertNotAdministrator 只 select role 的行为一致） */
    private User row(String role) {
        User u = new User();
        u.setId(TARGET_ID);
        u.setRole(role);
        return u;
    }

    /** 目标用户角色为 role 的 Service（只 mock UserMapper，该 Service 只依赖它） */
    private UserSanctionServiceImpl serviceFor(String role) {
        mapper = mock(UserMapper.class);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(row(role));
        return new UserSanctionServiceImpl(mapper);
    }

    /** 目标用户在库里查不到 */
    private UserSanctionServiceImpl serviceForMissingUser() {
        mapper = mock(UserMapper.class);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        return new UserSanctionServiceImpl(mapper);
    }

    // ==================================================================================
    //  三个审核侧入口：目标是管理员 → 10003，且不写库
    // ==================================================================================

    @Test
    @DisplayName("禁言：目标是管理员 → 10003，且一次 UPDATE 都不发")
    void muteRejectsAdministrator() {
        UserSanctionServiceImpl service = serviceFor("admin");
        BizException ex = assertThrows(BizException.class, () -> service.mute(TARGET_ID, 3, "违规"));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(mapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("永久封禁：目标是管理员 → 10003，且一次 UPDATE 都不发")
    void banPermanentlyRejectsAdministrator() {
        UserSanctionServiceImpl service = serviceFor("admin");
        BizException ex = assertThrows(BizException.class,
                () -> service.banPermanently(TARGET_ID, "违规"));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(mapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("限流：目标是管理员 → 10003，且一次 UPDATE 都不发")
    void limitRejectsAdministrator() {
        UserSanctionServiceImpl service = serviceFor("admin");
        BizException ex = assertThrows(BizException.class, () -> service.limit(TARGET_ID));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
        verify(mapper, never()).update(any(), any());
    }

    // ==================================================================================
    //  正常路径不受影响（防止"加闸加过头"把审核处置全拦了）
    // ==================================================================================

    @Test
    @DisplayName("禁言：普通用户 / 审核员照常生效（只拦 admin，不拦 auditor）")
    void muteStillWorksForNonAdmin() {
        for (String role : new String[]{"user", "auditor"}) {
            UserSanctionServiceImpl service = serviceFor(role);
            assertNotNull(service.mute(TARGET_ID, 3, "违规"));
            verify(mapper, times(1)).update(any(), any());
        }
    }

    @Test
    @DisplayName("永久封禁与限流：普通用户照常生效")
    void banAndLimitStillWorkForNormalUser() {
        UserSanctionServiceImpl banService = serviceFor("user");
        banService.banPermanently(TARGET_ID, "违规");
        verify(mapper, times(1)).update(any(), any());

        UserSanctionServiceImpl limitService = serviceFor("user");
        limitService.limit(TARGET_ID);
        verify(mapper, times(1)).update(any(), any());
    }

    // ==================================================================================
    //  设计分工：applyStatus 刻意不做该校验（管理端已有），且用户不存在时不报错
    // ==================================================================================

    @Test
    @DisplayName("applyStatus 不做角色校验 —— 那道闸在管理端（AdminServiceImpl）")
    void applyStatusKeepsPolicyAtCaller() {
        UserSanctionServiceImpl service = serviceFor("admin");
        service.applyStatus(TARGET_ID, "muted", null, "违规");
        verify(mapper, times(1)).update(any(), any());
    }

    @Test
    @DisplayName("目标用户不存在：不在校验处报错（保持原行为，UPDATE 影响 0 行）")
    void missingUserDoesNotThrowInGuard() {
        UserSanctionServiceImpl service = serviceForMissingUser();
        assertNotNull(service.mute(TARGET_ID, 1, "违规"));
        verify(mapper, times(1)).update(any(), any());
    }
}
