package com.campus.treehole.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 发布树洞请求 —— 对应 {@code POST /posts}（《接口文档.md》3.4.1）。
 *
 * <p><b>⭐ {@link #ttl} 用"秒"而不是枚举字符串</b>：
 * 前端下拉框显示"24 小时"、传值传 {@code 86400}。
 * 用秒的好处是<b>新增档位不需要改后端枚举</b>，
 * 且 {@code destroy_at = created_at + ttl_seconds} 的计算最直接。
 *
 * <p><b>⚠️ {@code ttl ≤ 24 小时} 的二次确认由前端负责</b>（BR-013）——
 * 服务端不做拦截，因为那是"提醒"而非"限制"。
 * 服务端只校验"是否是允许的档位值"，防止有人传 {@code ttl=1} 让内容秒消失
 * （那会让审核队列里出现一批刚入库就销毁的内容）。
 */
@Data
public class PostCreateRequest {

    /**
     * ⭐ 标题（≤60 字，选填）。
     *
     * <p><b>为什么选填而不是必填</b>：老客户端 / 第三方调用只传正文也能发帖，
     * 未传时由正文前 24 字派生（见 {@code PostServiceImpl.normalizeTitle}）。
     * <b>前端仍然强制用户填写</b>（1-60 字）—— 让作者自己提炼标题，
     * 比让系统截一段"半截话"当标题体验好得多。
     */
    @Size(max = 60, message = "标题不能超过 60 字")
    private String title;

    /** 正文：1-2000 字（与 {@code post.content} 的约束一致） */
    @NotBlank(message = "请输入内容")
    @Size(max = 2000, message = "内容不能超过 2000 字")
    private String content;

    /**
     * 图片路径列表（元素为 3.2.1 返回的 {@code url}）。
     *
     * <p>最多 9 张。传 {@code null} 或空数组表示无图。
     */
    @Size(max = 9, message = "最多只能上传 9 张图片")
    private List<String> images;

    /**
     * 情绪标签，默认 {@code none}（取值见《接口文档.md》1.4 的 {@code EmotionTag}）。
     *
     * <p>非法值在 Service 层回落到 {@code none} 而不是报错 ——
     * 情绪标签是**可选的辅助信息**，为它让整次发帖失败不值得。
     */
    private String emotionTag;

    /**
     * 定时销毁时长（**秒**）。
     *
     * <p>允许值：{@code 3600}（1 小时）/ {@code 21600}（6 小时）/ {@code 86400}（24 小时）/
     * {@code 604800}（7 天）/ {@code 0}（永久）。默认 {@code 86400}。
     *
     * <p><b>⚠️ 用 {@code @Min/@Max} 做宽松约束 + Service 层做精确档位校验</b>：
     * 注解只挡住明显离谱的值（负数、超大），
     * 精确的"必须是那几个档位"由 Service 判断并给出明确文案
     * （注解的报错文案无法表达"允许值有哪几个"）。
     */
    @Min(value = 0, message = "销毁时长不能为负")
    @Max(value = 604800, message = "销毁时长最长 7 天")
    private Integer ttl;

    /**
     * 匿名身份 ID（可选）。
     *
     * <p>若用户在发布页预览过身份则回传，避免服务端重复生成；
     * 不传则服务端生成。<b>服务端会校验该身份确实属于当前用户</b>——
     * 否则用户可以传别人的身份 ID 冒名发帖。
     */
    private Long anonymousIdentityId;
}
