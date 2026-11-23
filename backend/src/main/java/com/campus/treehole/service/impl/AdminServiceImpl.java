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
import com.campus.treehole.service.UserSanctionService;
import java.time.LocalDateTime;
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

    /**
     * ⭐ 账号状态的**唯一写入口**（项目硬约束第 6 条）。
     * 本类只判断"该不该改"，"怎么改"交给它 —— 两件事的变更理由完全不同。
     */
    private final UserSanctionService sanctionService;

    /** ⭐ 全站运行参数（限流阈值 / TTL 档位）—— 唯一的读入口 */
    private final com.campus.treehole.config.SystemParams params;
    /** ⭐ AI 阈值与 AI 配置**同源**：这里读写的是同一个 Bean 的同一个字段 */
    private final com.campus.treehole.ai.AiProperties aiProperties;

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
    // ==================================================================================
    //  3.11.2 禁言 / 封禁 / 解禁
    // ==================================================================================

    /** {@code muted} / {@code banned} 必须带天数 */
    private static final List<String> DAYS_REQUIRED_STATUS = List.of("muted", "banned");

    /** 处置天数上限（与文档一致） */
    private static final int MAX_BAN_DAYS = 365;

    @Override
    public com.campus.treehole.dto.response.AdminUserStatusResponse updateUserStatus(
            Long operatorId, Long userId,
            com.campus.treehole.dto.request.AdminUserStatusRequest request) {

        // ---- 1. 目标用户必须存在 ----
        User target = userMapper.selectById(userId);
        if (target == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "用户不存在或已注销");
        }

        // ---- 2. ⭐⭐⭐ 保护性约束：不能处置管理员账号 ----
        if ("admin".equals(target.getRole())) {
            log.warn("⭐ 拦截一次针对管理员账号的处置：operatorId={}, targetId={}", operatorId, userId);
            throw new BizException(ErrorCode.FORBIDDEN,
                    "不能处置管理员账号 —— 这是防止误操作把自己或同伴封禁的最后一道闸");
        }

        // ---- 3. 校验状态与天数（跨字段条件约束）----
        String status = request.getStatus() == null ? null : request.getStatus().trim();
        if (status == null || !ALLOWED_STATUS.contains(status)) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "status 只能是 normal / muted / limited / banned");
        }
        Integer banDays = request.getBanDays();
        LocalDateTime banUntil = null;
        if (DAYS_REQUIRED_STATUS.contains(status)) {
            if (banDays == null) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "禁言/封禁必须指定天数（0 表示永久）");
            }
            if (banDays < 0 || banDays > MAX_BAN_DAYS) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "处置天数只能是 0（永久）或 1~" + MAX_BAN_DAYS);
            }
            // ⭐ 0 表示永久 → banUntil 为 null（不设到期时间，只能人工解禁）
            banUntil = banDays == 0 ? null : LocalDateTime.now().plusDays(banDays);
        }

        // ---- 4. 记录变更前状态（审计快照需要）----
        String previousStatus = target.getStatus();
        LocalDateTime previousBanUntil = target.getBanUntil();

        // ---- 5. ⭐ 写入统一走 UserSanctionService（硬约束第 6 条）----
        //    本类不直接改 user 表：那样会出现"两个地方能改账号状态"，
        //    将来加横切逻辑（审计/通知）时必然漏掉一处。
        //    ⚠️ normal 时传 reason=null → 保留 ban_reason 作为处罚历史
        String reasonToStore = "normal".equals(status) ? null : request.getReason().trim();
        sanctionService.applyStatus(userId, status, banUntil, reasonToStore);

        log.info("账号状态已修改：operatorId={}, targetId={}, {} → {}, banUntil={}, 原因={}",
                operatorId, userId, previousStatus, status, banUntil, reasonToStore);

        // ---- 6. 组装响应（含前后快照供审计）----
        com.campus.treehole.dto.response.AdminUserStatusResponse resp =
                new com.campus.treehole.dto.response.AdminUserStatusResponse();
        resp.setUserId(userId);
        resp.setStatus(status);
        resp.setBanUntil(banUntil);
        resp.setPreviousStatus(previousStatus);
        resp.setPreviousBanUntil(previousBanUntil);
        return resp;
    }
    // ==================================================================================
    //  3.11.4 / 3.11.5 系统参数
    // ==================================================================================

    /** 限流值的上下界：0 等于禁言全站，999999 等于没有限制 */
    private static final int MIN_RATE = 1;
    private static final int MAX_RATE = 1000;

    @Override
    public com.campus.treehole.dto.response.ParamConfigResponse getParams() {
        return currentParams();
    }

    /**
     * 修改系统参数（部分更新）。
     *
     * <p><b>⭐⭐⭐ 先把 before 抄一份</b>：参数在内存单例里，改完就拿不到旧值 ——
     * 而审计要求"前后快照"（限流改错会让全站用户发不出帖，必须可追溯）。
     */
    @Override
    public com.campus.treehole.dto.response.ParamConfigUpdateResponse updateParams(
            com.campus.treehole.dto.request.ParamConfigRequest request) {
        com.campus.treehole.dto.response.ParamConfigResponse before = currentParams();

        // ---- 1. TTL 档位 ----
        if (request.getTtlOptions() != null) {
            List<Integer> options = request.getTtlOptions();
            if (options.isEmpty()) {
                throw new BizException(ErrorCode.PARAM_ERROR, "TTL 档位不能为空");
            }
            for (Integer o : options) {
                if (o == null || o < 0) {
                    throw new BizException(ErrorCode.PARAM_ERROR, "TTL 档位不能为负数");
                }
            }
            // ⭐⭐⭐ 必须含 0（永久）：否则用户将**无法选择永久保留**，
            //     而那是一个明确的隐私承诺（"我选永久就不会被删"）
            if (!options.contains(0)) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "TTL 档位必须包含 0（永久）—— 否则用户无法选择「永久保留」");
            }
            // ⭐ 档位不允许重复：重复项会让发布页出现两个一模一样的按钮，
            //    选中逻辑也会指向前一个，属于"看着能用、其实很怪"的状态
            if (new java.util.LinkedHashSet<>(options).size() != options.size()) {
                throw new BizException(ErrorCode.PARAM_ERROR, "TTL 档位不能重复");
            }
            // ⭐⭐⭐ 改档位时也要检查"当前默认值是否还在档位里"：
            //     只改档位、不传 defaultTtl 时若把默认值删掉，发布页会选不中默认值。
            //     必须在写入前校验 —— 否则校验失败时配置已经被改坏了一半。
            int targetDefault = request.getDefaultTtl() != null
                    ? request.getDefaultTtl() : params.getDefaultTtl();
            if (!options.contains(targetDefault)) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "默认 TTL(" + targetDefault + ") 必须属于新的 TTL 档位：" + options
                                + "；请同时修改默认值");
            }
            params.setTtlOptions(new ArrayList<>(options));
        }

        // ---- 2. 默认 TTL 必须落在档位里 ----
        if (request.getDefaultTtl() != null) {
            int def = request.getDefaultTtl();
            List<Integer> options = params.getTtlOptions();
            // ⭐⭐⭐ 配置之间的引用一致性：默认值不在档位里，
            //     前端下拉框会**选不中默认值**，用户看到一个"没有选中项"的选择器
            if (!options.contains(def)) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "defaultTtl(" + def + ") 必须是 TTL 档位之一：" + options);
            }
            params.setDefaultTtl(def);
        }

        // ---- 3. 各限流值（1~1000）----
        applyLimit(request.getPostRateLimit(), params.getPostRateLimit(), "postRateLimit", true);
        applyLimit(request.getCommentRateLimit(), params.getCommentRateLimit(), "commentRateLimit", false);
        applyLimit(request.getReportRateLimit(), params.getReportRateLimit(), "reportRateLimit", false);
        applyLimit(request.getSearchRateLimit(), params.getSearchRateLimit(), "searchRateLimit", false);
        applyLimit(request.getUploadRateLimit(), params.getUploadRateLimit(), "uploadRateLimit", false);
        applyLimit(request.getRegenerateLimit(), params.getRegenerateLimit(), "regenerateLimit", false);

        // ---- 4. AI 阈值：⭐ 写的是 AiProperties（与 AI 配置**同源**）----
        if (request.getAiAuditThreshold() != null) {
            aiProperties.setAuditThreshold(request.getAiAuditThreshold().doubleValue());
        }

        com.campus.treehole.dto.response.ParamConfigResponse after = currentParams();
        log.info("系统参数已更新：defaultTtl={}, postPerHour={}, aiThreshold={}",
                after.getDefaultTtl(), after.getPostRateLimit().getPerHour(), after.getAiAuditThreshold());

        com.campus.treehole.dto.response.ParamConfigUpdateResponse resp =
                new com.campus.treehole.dto.response.ParamConfigUpdateResponse();
        resp.setBefore(before);
        resp.setAfter(after);
        return resp;
    }

    @Override
    public com.campus.treehole.dto.response.ParamConfigUpdateResponse resetParams() {
        com.campus.treehole.dto.response.ParamConfigResponse before = currentParams();
        // ⭐ 全站参数回启动快照；AI 阈值与 AI 配置同源，只恢复阈值本身，
        //    不把「自动处置 / 回复」等 AI 能力开关一起改掉（那是 AI 配置页的职责）
        params.resetToDefaults();
        aiProperties.resetAuditThresholdToDefault();
        com.campus.treehole.dto.response.ParamConfigResponse after = currentParams();
        log.info("系统参数已恢复默认：defaultTtl={}, postPerHour={}, aiThreshold={}",
                after.getDefaultTtl(), after.getPostRateLimit().getPerHour(), after.getAiAuditThreshold());

        com.campus.treehole.dto.response.ParamConfigUpdateResponse resp =
                new com.campus.treehole.dto.response.ParamConfigUpdateResponse();
        resp.setBefore(before);
        resp.setAfter(after);
        return resp;
    }

    /**
     * 应用一项限流配置（部分更新 + 上下界校验）。
     *
     * <p><b>⭐⭐ 为什么必须有上下界</b>：
     * <ul>
     *   <li>{@code 0} → <b>等于禁言全站</b>（所有请求都超限），
     *       而管理员会以为"我只是想严格一点"</li>
     *   <li>{@code 999999} → 等于没有限制（形同取消防刷）</li>
     * </ul>
     * <b>一个手滑就能造成全站不可用，必须由校验拦住。</b>
     */
    private void applyLimit(Object requestLimit, Object target, String name, boolean allowDay) {
        // ⚠️ null 表示"本次不改这一项"（部分更新语义）—— 必须先返回，
        //    否则下面 getClass() 会 NPE，而它会被 catch 成"参数写入失败"，误导性极强
        if (requestLimit == null) {
            return;
        }
        // 用反射避免写六个几乎一样的分支（字段结构完全一致）
        try {
            Integer perHour = (Integer) requestLimit.getClass().getMethod("getPerHour").invoke(requestLimit);
            Integer perMinute = (Integer) requestLimit.getClass().getMethod("getPerMinute").invoke(requestLimit);
            Integer perDay = (Integer) requestLimit.getClass().getMethod("getPerDay").invoke(requestLimit);
            Integer value = perHour != null ? perHour : perMinute;
            if (value != null) {
                checkRate(value, name);
                target.getClass().getMethod("setPerHour", int.class).invoke(target, value);
            }
            if (allowDay && perDay != null) {
                checkRate(perDay, name + ".perDay");
                target.getClass().getMethod("setPerDay", Integer.class).invoke(target, perDay);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            // ⚠️ 反射失败说明内部结构不一致（不该发生）—— 必须显式报错，
            //    绝不能"静默跳过"，否则管理员会以为改成功了
            throw new BizException(ErrorCode.SYSTEM_ERROR, "参数写入失败：" + name);
        }
    }

    private void checkRate(int value, String name) {
        if (value < MIN_RATE || value > MAX_RATE) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    name + " 必须在 " + MIN_RATE + "~" + MAX_RATE + " 之间"
                            + "（0 等于禁言全站，超大值等于没有限制）");
        }
    }

    /** 组装当前参数（⭐ aiAuditThreshold 取自 AiProperties，保证同源） */
    private com.campus.treehole.dto.response.ParamConfigResponse currentParams() {
        com.campus.treehole.dto.response.ParamConfigResponse c =
                new com.campus.treehole.dto.response.ParamConfigResponse();
        c.setTtlOptions(new ArrayList<>(params.getTtlOptions()));
        c.setDefaultTtl(params.getDefaultTtl());
        c.setPostRateLimit(toView(params.getPostRateLimit(), false));
        c.setCommentRateLimit(toView(params.getCommentRateLimit(), false));
        c.setReportRateLimit(toView(params.getReportRateLimit(), false));
        c.setSearchRateLimit(toView(params.getSearchRateLimit(), true));
        c.setUploadRateLimit(toView(params.getUploadRateLimit(), true));
        c.setRegenerateLimit(toView(params.getRegenerateLimit(), true));
        c.setAiAuditThreshold(java.math.BigDecimal.valueOf(aiProperties.getAuditThreshold()));
        return c;
    }

    /** 内部结构 → 响应视图（按分钟的场景把数值放进 perMinute，字段名与文档一致） */
    private com.campus.treehole.dto.response.ParamConfigResponse.LimitView toView(
            com.campus.treehole.config.SystemParams.Limit limit, boolean perMinute) {
        com.campus.treehole.dto.response.ParamConfigResponse.LimitView v =
                new com.campus.treehole.dto.response.ParamConfigResponse.LimitView();
        if (perMinute) {
            v.setPerMinute(limit.getPerHour());
        } else {
            v.setPerHour(limit.getPerHour());
        }
        v.setPerDay(limit.getPerDay());
        return v;
    }
}