package com.campus.treehole.config;

import jakarta.annotation.PostConstruct;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 系统运行参数（《接口文档.md》3.11.4 / 3.11.5）—— 可在线调整的全站参数。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 这个类存在的唯一意义：让"参数配置"真的生效</h2>
 *
 * <p>如果管理端改完参数、数据库里存了、接口也返回了，
 * 但业务代码还在用硬编码常量 —— <b>那配置页就是个摆设</b>，
 * 而且是最危险的一种摆设：<b>管理员会以为自己调整了限流，实际上什么都没变</b>。
 *
 * <p>因此本项目所有限流阈值、TTL 档位<b>都从这里读</b>：
 * {@code PostServiceImpl} / {@code CommentServiceImpl} / {@code ReportServiceImpl} /
 * {@code UploadServiceImpl} / {@code AuthServiceImpl}（身份重随机）/ 搜索。
 *
 * <h2>⚠️ 存储位置：内存（与 {@code AiProperties} 一致）</h2>
 *
 * <p>本项目没有参数表（schema 只有 15 张表）。改后的值<b>立即生效但重启回到
 * {@code application.yml} 的默认值</b> —— 已在接口文档如实记录该取舍。
 * 持久化需要新增配置表，属于表结构变更，本次未做。
 *
 * <h2>⭐⭐ {@code aiAuditThreshold} 与 AI 配置<b>共享同一个值</b></h2>
 *
 * <p>文档明确要求："参数中心和 AI 配置里都出现 `aiAuditThreshold`，
 * <b>这是刻意的冗余</b> —— 两处读的是同一个值，改任意一处都生效。
 * <b>（实现时注意：不要做成两个独立的存储。）</b>"
 *
 * <p>因此本类<b>不存</b>阈值，而是由 {@code AdminService} 读写
 * {@link com.campus.treehole.ai.AiProperties#getAuditThreshold()} ——
 * <b>单一事实源，从结构上杜绝"两个存储不一致"</b>。
 */
@Data
@Component
@ConfigurationProperties(prefix = "treehole.params")
public class SystemParams {

    /**
     * TTL 档位（秒）。
     *
     * <p><b>⭐ {@code 0} 表示永久</b>：服务端收到 {@code 0} 应转成
     * {@code ttl_seconds = null} 落库（前端下拉框 value 统一为数字更好处理）。
     */
    private List<Integer> ttlOptions = new ArrayList<>(List.of(3600, 21600, 86400, 604800, 0));

    /** 默认 TTL（必须是 {@link #ttlOptions} 里的之一） */
    private int defaultTtl = 86400;

    /** 发帖频率限制 */
    private Limit postRateLimit = new Limit(10, 30);

    /** 评论频率限制 */
    private Limit commentRateLimit = new Limit(30, null);

    /** 举报频率限制 */
    private Limit reportRateLimit = new Limit(30, null);

    /** 搜索频率限制（按分钟，存在 {@code perHour} 字段里 —— 见 {@link Limit} 的说明） */
    private Limit searchRateLimit = new Limit(30, null);

    /** 上传频率限制 */
    private Limit uploadRateLimit = new Limit(20, null);

    /** 身份"换一个"频率限制 */
    private Limit regenerateLimit = new Limit(20, null);

    /**
     * 启动时的默认值快照 —— 管理端「恢复默认参数」用。
     *
     * <p>默认值来自 {@code application.yml}，<b>不在代码里再写一份常量</b>：
     * 两处默认值迟早会不一致，而"恢复默认后行为仍不对"是最难排查的一类问题。
     */
    private transient Defaults defaults;

    @PostConstruct
    void captureDefaults() {
        if (defaults == null) {
            defaults = new Defaults(this);
        }
    }

    /** 恢复为启动时的默认参数（内存值；重启本来也会回到 yml 值） */
    public void resetToDefaults() {
        Defaults d = defaults;
        if (d == null) {
            return;
        }
        this.ttlOptions = new ArrayList<>(d.ttlOptions);
        this.defaultTtl = d.defaultTtl;
        this.postRateLimit = new Limit(d.postPerHour, d.postPerDay);
        this.commentRateLimit = new Limit(d.commentPerHour, null);
        this.reportRateLimit = new Limit(d.reportPerHour, null);
        this.searchRateLimit = new Limit(d.searchPerHour, null);
        this.uploadRateLimit = new Limit(d.uploadPerHour, null);
        this.regenerateLimit = new Limit(d.regeneratePerHour, null);
    }

    /** 默认值快照（只读拷贝） */
    private static final class Defaults {
        private final List<Integer> ttlOptions;
        private final int defaultTtl;
        private final int postPerHour;
        private final Integer postPerDay;
        private final int commentPerHour;
        private final int reportPerHour;
        private final int searchPerHour;
        private final int uploadPerHour;
        private final int regeneratePerHour;

        private Defaults(SystemParams p) {
            this.ttlOptions = new ArrayList<>(p.ttlOptions);
            this.defaultTtl = p.defaultTtl;
            this.postPerHour = p.postRateLimit.getPerHour();
            this.postPerDay = p.postRateLimit.getPerDay();
            this.commentPerHour = p.commentRateLimit.getPerHour();
            this.reportPerHour = p.reportRateLimit.getPerHour();
            this.searchPerHour = p.searchRateLimit.getPerHour();
            this.uploadPerHour = p.uploadRateLimit.getPerHour();
            this.regeneratePerHour = p.regenerateLimit.getPerHour();
        }
    }

    /**
     * 频率限制值。
     *
     * <p><b>⚠️ 为什么"每分钟"的限制也放在 {@code perHour} 字段里</b>：
     * 文档 3.11.4 的响应里搜索是 {@code {perMinute}}、上传是 {@code {perHour}}，
     * 但为了让本类只用一个结构、且<b>不把"单位"这种易错信息散落在代码里</b>，
     * 统一用"每窗口次数"表达：<b>由调用方决定窗口长度</b>
     * （搜索传 {@code Duration.ofMinutes(1)}、上传/举报/评论传 {@code Duration.ofHours(1)}）。
     *
     * <p>代价是字段名 {@code perHour} 在搜索场景下语义不准 —— 这是刻意的取舍：
     * <b>宁可字段名不够精确，也不要五套结构体各写一遍</b>。
     */
    @Data
    public static class Limit {

        /** 窗口内首次数上限（搜索/上传/重随机这些是"每分钟"，其余是"每小时"） */
        private int perHour;

        /** 每日上限（仅发帖有；{@code null} 表示不限制） */
        private Integer perDay;

        public Limit() {
        }

        public Limit(int perHour, Integer perDay) {
            this.perHour = perHour;
            this.perDay = perDay;
        }
    }
}
