package com.campus.treehole.dto.response;

import lombok.Data;

import java.util.List;

/**
 * 公开的站点配置 —— {@code GET /config/public}（匿名可访问）。
 *
 * <p><b>⭐ 为什么发布页需要它</b>：TTL 档位与默认值由管理员在参数中心维护，
 * 若发布页仍用前端写死的 5 个档位，就会出现
 * <b>"管理员加了一个 2 小时档位，用户却选不到"</b>，
 * 或者"管理员删掉了 7 天档位，用户仍能提交、后端才报错"。
 *
 * <p><b>⚠️ 只暴露"用户需要知道的"两个字段</b>：
 * 限流阈值、AI 阈值属于治理策略，不能出现在公开接口里。
 */
@Data
public class PublicConfigResponse {

    /** 可选的定时销毁档位（秒，{@code 0} 表示永久） */
    private List<Integer> ttlOptions;

    /** 默认 TTL（必定属于 {@link #ttlOptions}） */
    private Integer defaultTtl;
}
