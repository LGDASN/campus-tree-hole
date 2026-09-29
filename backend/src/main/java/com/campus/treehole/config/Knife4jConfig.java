package com.campus.treehole.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 接口文档配置（Knife4j）。
 *
 * <p>启动后访问：<b>http://localhost:8080/api/v1/doc.html</b>
 * （注意带 context-path {@code /api/v1}）
 *
 * <p>日常联调优先用 Knife4j 自测接口，确认无误再通知前端；
 * Apifox / Postman 用于回归集合（见《开发组件清单.md》第四章）。
 */
@Configuration
public class Knife4jConfig {

    @Bean
    public OpenAPI treeHoleOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("匿名校园树洞系统 接口文档")
                        .description("""
                                面向本校在校生的匿名树洞社区。

                                **通用约定**
                                - 统一响应结构 `{code, message, data}`，`code=0` 表示成功
                                - 认证：请求头 `Authorization: Bearer <token>`
                                - 用户端信息流用游标分页 `cursor`/`size`；管理端列表用 `page`/`size`
                                - 错误码见《接口文档.md》1.3 节

                                **安全约定**
                                - 用户端接口响应体**不含** `userId` / `phone` / `ip`
                                - 审核端出参用 `AuditPostVO`，只含匿名身份，不含真实账号
                                """)
                        .version("v1.0")
                        .contact(new Contact().name("campus-tree-hole 项目组")));
    }
}
