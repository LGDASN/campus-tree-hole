package com.campus.treehole.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 密码与鉴权相关 Bean 配置。
 *
 * <p><b>⭐ 本项目不引入 Spring Security 框架</b>（《开发组件清单.md》2.2），
 * 只单独使用其 {@code spring-security-crypto} 模块做密码哈希 ——
 * 鉴权由自研的 JWT 过滤器 + 三级注解 + 拦截器完成。
 * 这样既拿到了经过充分验证的 BCrypt 实现，又不必承担整个框架的学习与配置成本。
 *
 * <p><b>⚠️ 为什么用 BCrypt 而不是 MD5/SHA</b>：
 * MD5/SHA 是快速哈希，专为"快"设计，用 GPU 每秒可尝试数十亿次，配合彩虹表几乎等于明文。
 * BCrypt 内置盐值（同一密码每次结果不同，彩虹表失效）+ 可调工作因子（故意慢），
 * 是密码存储的标准选择。
 */
@Configuration
public class SecurityConfig {

    /**
     * 密码编码器。
     *
     * <p>强度 10 是 Spring 默认值：单次校验约几十毫秒 ——
     * 对正常登录完全无感，但让暴力破解的成本提高约 4 个数量级。
     *
     * <p><b>注意：不要为了让登录"更快"降低强度。</b> 登录慢几十毫秒没人会察觉，
     * 而密码被爆破的代价是账号全军覆没。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }
}
