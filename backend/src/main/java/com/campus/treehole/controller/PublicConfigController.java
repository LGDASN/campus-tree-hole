package com.campus.treehole.controller;

import com.campus.treehole.common.result.Result;
import com.campus.treehole.config.SystemParams;
import com.campus.treehole.dto.response.PublicConfigResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;

/**
 * 公开配置接口（无需登录）。
 *
 * <p><b>⭐ 存在的唯一原因：让"参数配置"真正作用到用户端</b>。
 * TTL 档位在管理端可增删，如果发布页不读它，那这个配置项就只是管理页上的装饰。
 *
 * <p><b>⚠️ 只返回用户端需要的字段</b>（TTL 档位与默认值）。
 * 限流阈值、AI 阈值属于治理策略，<b>不能公开</b> ——
 * 知道"每小时能发 10 条"的人会精准卡在阈值边缘刷屏。
 *
 * <p>本类方法均未标三级鉴权注解，因此 {@code AuthInterceptor} 自动放行。
 */
@Tag(name = "02. 公开配置", description = "发布页所需的公开参数（TTL 档位 / 默认值）")
@RestController
@RequiredArgsConstructor
public class PublicConfigController {

    private final SystemParams params;

    /**
     * 公开配置 —— {@code GET /config/public}。
     */
    @Operation(summary = "查询公开配置（TTL 档位与默认值）",
            description = """
                    返回发布页需要的定时销毁档位与默认值。**未登录可访问**（游客也能浏览/注册流程）。

                    **⭐ 数据源是参数中心**：管理员在「参数配置」里增删档位、改默认值后，
                    发布页刷新即可看到变化，**不需要改前端代码**。

                    **只暴露 TTL 相关字段**：限流阈值与 AI 阈值不在此接口返回。
                    """)
    @GetMapping("/config/public")
    public Result<PublicConfigResponse> getPublicConfig() {
        PublicConfigResponse resp = new PublicConfigResponse();
        // ⭐ 拷贝一份返回，避免调用方（或序列化过程）反向改到单例里的 list
        resp.setTtlOptions(new ArrayList<>(params.getTtlOptions()));
        resp.setDefaultTtl(params.getDefaultTtl());
        return Result.success(resp);
    }
}
