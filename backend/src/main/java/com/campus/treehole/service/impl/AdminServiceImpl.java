package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.result.PageResult;
import com.campus.treehole.common.util.MaskUtil;
import com.campus.treehole.dto.response.UserListItemResponse;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.AdminService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端服务实现（《接口文档.md》3.11）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminServiceImpl implements AdminService {

    private final UserMapper userMapper;
    private final PostMapper postMapper;

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    /** 允许的角色与状态（非法值一律报错，不静默忽略） */
    private static final List<String> ALLOWED_ROLES = List.of("user", "auditor", "admin");
    private static final List<String> ALLOWED_STATUS = List.of("normal", "muted", "limited", "banned");

    // ==================================================================================
    //  3.11.1 用户列表
    // ==================================================================================

    /**
     * 用户列表。
     *
     * <p><b>⭐⭐⭐ 手机号精确匹配，绝不模糊</b>：
     * {@code LIKE '138%'} 等于向管理员提供了一个"号段枚举"接口 ——
     * 输入 {@code 138} 就能列出所有 138 开头的注册用户，
     * <b>这在隐私上是不可接受的</b>（即使调用者是管理员）。
     * 因此这里用 {@code eq}，并且对入参做格式校验（必须是 11 位手机号）。
     *
     * <p><b>⭐⭐ 出参全部脱敏</b>：见 {@link UserListItemResponse} 的说明。
     * <b>本方法刻意不返回 {@code User} 实体</b>，而是逐字段搬进专用 VO ——
     * 这样 {@code User} 将来加任何字段（比如再加密的密码、登录 IP）
     * 都<b>不会自动泄露到接口</b>。
     */
    @Override
    public PageResult<UserListItemResponse> listUsers(String phone, String school, String status,
                                                      String role, Integer page, Integer size) {
        int pageNo = normalizePage(page);
        int pageSize = normalizeSize(size);
        String st = normalizeEnum(status, ALLOWED_STATUS, "status");
        String rl = normalizeEnum(role, ALLOWED_ROLES, "role");
        String ph = normalizePhoneForExactMatch(phone);

        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        // ⭐⭐⭐ 精确匹配（不是 likeRight / like）
        if (ph != null) {
            wrapper.eq(User::getPhone, ph);
        }
        if (school != null && !school.isBlank()) {
            wrapper.eq(User::getSchool, school.trim());
        }
        if (st != null) {
            wrapper.eq(User::getStatus, st);
        }
        if (rl != null) {
            wrapper.eq(User::getRole, rl);
        }
        // 新注册的排前面（与"最近注册"的排查习惯一致）
        wrapper.orderByDesc(User::getId);

        // ⭐ 用 MyBatis-Plus 分页插件（已配置 PaginationInnerInterceptor + maxLimit=500）
        Page<User> p = userMapper.selectPage(new Page<>(pageNo, pageSize), wrapper);

        List<User> users = p.getRecords();
        Map<Long, Long> postCounts = loadPostCounts(users);
        Map<Long, Long> violationCounts = loadViolationCounts(users);

        List<UserListItemResponse> items = new ArrayList<>(users.size());
        for (User u : users) {
            UserListItemResponse item = new UserListItemResponse();
            item.setUserId(u.getId());
            // ⭐⭐ 脱敏：管理端也不给完整手机号
            item.setPhone(MaskUtil.maskPhone(u.getPhone()));
            item.setSchool(u.getSchool());
            item.setRole(u.getRole());
            item.setStatus(u.getStatus());
            item.setBanUntil(u.getBanUntil());
            item.setBanReason(u.getBanReason());
            item.setPostCount(postCounts.getOrDefault(u.getId(), 0L));
            item.setViolationCount(violationCounts.getOrDefault(u.getId(), 0L));
            item.setCreatedAt(u.getCreatedAt());
            items.add(item);
        }

        log.debug("管理员查询用户列表：手机号筛选={}, 学校={}, 状态={}, 角色={}, 命中 {} 条",
                ph == null ? "无" : "已脱敏", school, st, rl, p.getTotal());
        return PageResult.of(items, p.getTotal(), pageNo, pageSize);
    }

    // ==================================================================================
    //  批量统计（避免 N+1）
    // ==================================================================================

    /**
     * 批量统计这一页用户的发帖数。
     *
     * <p><b>⭐ 一次查询搞定，与用户数无关</b>：若逐用户查，20 个用户就是 20 次查询。
     *
     * <p>⚠️ 这里用 {@code anonymous_identity} 关联：{@code post} 表<b>没有 userId</b>
     * （匿名隔离的设计要求），用户与其帖子的唯一联系是
     * {@code post.anonymous_identity_id → anonymous_identity.user_id}。
     */
    private Map<Long, Long> loadPostCounts(List<User> users) {
        Map<Long, Long> counts = new HashMap<>();
        if (users.isEmpty()) {
            return counts;
        }
        List<Long> ids = new ArrayList<>(users.size());
        for (User u : users) {
            ids.add(u.getId());
        }
        List<Map<String, Object>> rows = postMapper.countByOwnerIds(ids);
        for (Map<String, Object> row : rows) {
            Object ownerId = row.get("ownerId");
            Object cnt = row.get("cnt");
            if (ownerId instanceof Number n && cnt instanceof Number c) {
                counts.put(n.longValue(), c.longValue());
            }
        }
        return counts;
    }

    /**
     * 批量统计这一页用户的累计违规次数（被处置过的审核任务数）。
     *
     * <p><b>⭐ 与审核端 {@code previousViolations} 口径一致</b>：
     * 只统计 {@code status='done'} 且结果为 {@code limit/block/ban} 的任务 ——
     * <b>{@code pass} 不计入</b>（否则被误判后平反的内容也会算成前科）。
     */
    private Map<Long, Long> loadViolationCounts(List<User> users) {
        Map<Long, Long> counts = new HashMap<>();
        if (users.isEmpty()) {
            return counts;
        }
        List<Long> ids = new ArrayList<>(users.size());
        for (User u : users) {
            ids.add(u.getId());
        }
        List<Map<String, Object>> rows = postMapper.countViolationsByOwnerIds(ids);
        for (Map<String, Object> row : rows) {
            Object ownerId = row.get("ownerId");
            Object cnt = row.get("cnt");
            if (ownerId instanceof Number n && cnt instanceof Number c) {
                counts.put(n.longValue(), c.longValue());
            }
        }
        return counts;
    }

    // ==================================================================================
    //  参数校验
    // ==================================================================================

    private int normalizePage(Integer page) {
        if (page == null) {
            return 1;
        }
        if (page < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "page 必须从 1 开始");
        }
        return page;
    }

    private int normalizeSize(Integer size) {
        if (size == null) {
            return DEFAULT_PAGE_SIZE;
        }
        if (size < 1) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 必须为正整数");
        }
        if (size > MAX_PAGE_SIZE) {
            throw new BizException(ErrorCode.PARAM_ERROR, "size 最大为 " + MAX_PAGE_SIZE);
        }
        return size;
    }

    private String normalizeEnum(String value, List<String> allowed, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (!allowed.contains(v)) {
            // ⭐ 指明合法取值：管理员打错字时能自我纠正
            throw new BizException(ErrorCode.PARAM_ERROR,
                    name + " 取值非法：" + v + "（可选 " + String.join(" / ", allowed) + "）");
        }
        return v;
    }

    /**
     * 校验手机号（**精确匹配**用）。
     *
     * <p><b>⭐ 为什么要校验格式而不是直接透传</b>：
     * 如果允许传 {@code "138"}，虽然没有 {@code LIKE} 也不会匹配到别人，
     * 但<b>更容易出问题的是"将来有人把它改成 likeRight"</b> ——
     * 那时一个 3 位入参就会变成一次号段枚举。
     * <b>在入口就要求"必须是完整手机号"，等于给这条规则上了一把锁。</b>
     */
    private String normalizePhoneForExactMatch(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String v = phone.trim();
        if (!v.matches("^1[3-9]\\d{9}$")) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "手机号需完整填写（11 位），不支持按号段模糊查询");
        }
        return v;
    }
}
