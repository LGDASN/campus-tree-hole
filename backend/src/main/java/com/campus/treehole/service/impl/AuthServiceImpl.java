package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.config.SchoolConfig;
import com.campus.treehole.dto.request.RegisterRequest;
import com.campus.treehole.dto.response.LoginResponse;
import com.campus.treehole.entity.User;
import com.campus.treehole.enums.UserRole;
import com.campus.treehole.enums.UserStatus;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.security.JwtUtil;
import com.campus.treehole.service.AuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证与账号服务实现（《接口文档.md》3.1）。
 *
 * <p><b>当前实现范围</b>：注册 3.1.1。登录 / 退出 / 改密将在后续任务中补充。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final SchoolConfig schoolConfig;

    /**
     * 注册 —— 对应 {@code POST /auth/register}（3.1.1）。
     *
     * <p><b>执行顺序（顺序本身是设计的一部分，不要重排）</b>：
     * <ol>
     *   <li><b>同意公约校验</b> —— 放在最前。未同意时不应读取或写入任何用户数据，
     *       这是合规要求（BR-004）而非普通字段校验</li>
     *   <li><b>学校校验</b> —— 在查库之前做。学校非法是"参数问题"，
     *       不该产生一次数据库查询；同时也避免用它去探测手机号是否存在</li>
     *   <li><b>手机号判重（SELECT）</b> —— 目的是给出友好提示</li>
     *   <li><b>落库（INSERT）</b> —— <b>真正的唯一性保证</b>，靠 {@code uk_phone}</li>
     *   <li>签发 token 返回</li>
     * </ol>
     *
     * <p><b>⭐ 为什么第 3 步和第 4 步都要做（不是重复劳动）</b>：
     * 第 3 步的 SELECT 在并发下<b>必然会漏</b> —— 两个请求可能同时查到"未注册"。
     * 但它能把 99% 的重复注册拦在写库前，给出明确提示；
     * 第 4 步的唯一索引才是最终防线，负责那 1% 的并发情形。
     * 两者职责不同：一个管体验，一个管正确性。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public LoginResponse register(RegisterRequest request) {
        // ---- 1. 必须显式同意公约（BR-004：不得默认勾选）----
        if (!Boolean.TRUE.equals(request.getAgreed())) {
            throw new BizException(ErrorCode.PARAM_ERROR, "请先阅读并同意社区公约与隐私政策");
        }

        String phone = request.getPhone().trim();
        String school = request.getSchool().trim();

        // ---- 2. 学校必须在启用列表内（内容围墙，FR-ACC-003）----
        if (!schoolConfig.isAllowed(school)) {
            throw new BizException(ErrorCode.PARAM_ERROR, "暂不支持该学校，请从列表中选择");
        }

        // ---- 3. 手机号判重（体验层：给出明确提示）----
        // 注意用 selectCount 而非 selectOne：不把整个 User 对象（含 passwordHash）取进内存
        Long exists = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getPhone, phone));
        if (exists != null && exists > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "该手机号已注册，请直接登录");
        }

        // ---- 4. 落库（正确性层：uk_phone 唯一索引兜底并发）----
        User user = new User();
        user.setPhone(phone);
        // ⭐ BCrypt 加盐哈希：同一密码每次结果不同，彩虹表失效
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setSchool(school);
        user.setRole(UserRole.USER.getCode());          // 注册一律普通用户；管理端账号不开放注册
        user.setStatus(UserStatus.NORMAL.getCode());

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 并发重复注册：两个请求同时通过了第 3 步，这里由唯一索引拦住。
            // 对外与第 3 步返回同一个码和同一句文案 ——
            // 用户不应该感知到"我是被 SELECT 拦的还是被索引拦的"。
            log.warn("并发重复注册被唯一索引拦截：phone={}", maskPhone(phone));
            throw new BizException(ErrorCode.PARAM_ERROR, "该手机号已注册，请直接登录");
        }

        // ---- 5. 注册即登录：直接签发 token ----
        String token = jwtUtil.generate(user.getId(), user.getRole(), user.getSchool());

        log.info("新用户注册成功：userId={}, school={}", user.getId(), school);

        LoginResponse response = new LoginResponse();
        response.setToken(token);
        response.setUserId(user.getId());
        response.setRole(user.getRole());
        response.setSchool(user.getSchool());
        response.setStatus(user.getStatus());
        return response;
    }

    /**
     * 手机号脱敏，仅用于日志。
     *
     * <p>日志也是会泄露的（运维能看、可能被采集），因此手机号进日志一律脱敏。
     * 完整实现见 {@code MaskUtil}（阶段二补齐后由那里统一提供）。
     */
    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "***";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
