package com.campus.treehole.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 编辑帖子请求 —— 对应 {@code PUT /posts/{id}}（《接口文档.md》3.4.2）。
 *
 * <p><b>⭐ 本 DTO 是"部分更新"语义：不传的字段 = 不改</b>
 *
 * <p>这与"全量覆盖"的区别很重要：若按全量语义，用户只想改情绪标签时
 * 也必须把正文和图片原样传回来 —— 任何一处漏传都会把内容清空。
 * <b>而"不传=不改"的语义下，漏传最多是"没改到"，不会造成数据丢失。</b>
 * 失败的方向是安全的。
 *
 * <p><b>⭐⭐ 但 {@code images} 有一个例外：必须区分"没传"与"传了空数组"</b>
 *
 * <p>文档明确写了"**传空数组表示清空图片**"。而 Java 里这两种情况都是 {@code null}：
 * <ul>
 *   <li>请求体里<b>没有</b> {@code images} 字段 → {@code null} → 意思是"别动图片"</li>
 *   <li>请求体里 {@code "images": []} → Jackson 反序列化为 {@code null}
 *       <b>或</b>空列表（取决于配置）→ 意思是"清空图片"</li>
 * </ul>
 *
 * <p>因此本类用 {@link #imagesPresent} 这个<b>显式标记</b>来区分：
 * Jackson 只要在 JSON 中看到 {@code images} 这个 key，
 * 就会调用 setter（见下面的自定义 setter），从而把标记置为 {@code true}。
 * <b>不依赖"空列表 vs null"来区分，因为那取决于序列化配置、不可靠。</b>
 */
@Data
public class PostUpdateRequest {

    /**
     * 新正文（1-2000 字）。{@code null} 表示不改正文。
     *
     * <p><b>⚠️ 空串不是"清空正文"而是非法值</b>：
     * 帖子的正文是必填的（{@code post.content} 为 {@code NOT NULL}），
     * 清空正文应当用删除帖子而不是编辑。因此 {@code @Size(min = 1)} 会拒绝空串。
     */
    @Size(min = 1, max = 2000, message = "内容需为 1-2000 字")
    private String content;

    /**
     * 新标题（1-60 字）。{@code null} 表示不改标题。
     *
     * <p><b>⚠️ 与正文一样，空串会被 {@code @Size(min = 1)} 拒绝</b>：
     * 标题不允许"改成空"—— 那会让列表与热门区出现一条没有标题的帖子。
     */
    @Size(min = 1, max = 60, message = "标题需为 1-60 字")
    private String title;

    /**
     * 新图片列表（最多 9 张）。
     *
     * <p><b>⚠️ 不要直接读这个字段来判断"用户是否传了 images"</b> ——
     * 请用 {@link #isImagesPresent()}。原因见类注释。
     */
    @Size(max = 9, message = "最多只能上传 9 张图片")
    private List<String> images;

    /**
     * 用户是否在请求体里**显式提供了** {@code images} 字段。
     *
     * <p>{@code true} + {@link #images} 为 {@code null}/空 → <b>清空图片</b>；
     * {@code false} → <b>不动图片</b>。
     */
    private boolean imagesPresent;

    /**
     * 新情绪标签。{@code null} 表示不改。
     *
     * <p>非法值静默回落为 {@code none}（与发帖一致）——
     * 情绪标签是可选辅助信息，不为它让整次编辑失败。
     */
    private String emotionTag;

    /**
     * 自定义 setter —— <b>Jackson 一旦在 JSON 中看到 {@code images} 这个 key 就会调用它</b>，
     * 因此它是"用户是否提供了该字段"的可靠信号。
     *
     * <p><b>⭐ 为什么不用 {@code @JsonSetter} 或额外的 {@code Optional} 包装</b>：
     * 那样要引入 Jackson 注解或改变字段类型，让 DTO 与"纯数据载体"的定位不符。
     * 一个 setter 里置标记是改动最小、最直白的做法。
     *
     * <p><b>⚠️ 注意 Lombok 的 {@code @Data} 会生成 {@code setImages}</b>，
     * 本方法<b>手写并覆盖</b>它（同签名同返回类型，Lombok 检测到已存在就不再生成）。
     */
    public void setImages(List<String> images) {
        this.images = images;
        this.imagesPresent = true;
    }

    /** 见 {@link #imagesPresent} 的说明（{@code @Data} 会为 boolean 生成 {@code isXxx} 形式的 getter） */
    public boolean isImagesPresent() {
        return imagesPresent;
    }

    /**
     * 是否所有可编辑字段都没传（空请求体）。
     *
     * <p>Service 用它拒绝"什么都没改"的请求 ——
     * 空请求会让检测重跑一遍、{@code updated_at} 被刷新，但内容毫无变化，
     * 属于无意义的写入。
     */
    public boolean isEmptyRequest() {
        return content == null && title == null && !imagesPresent && emotionTag == null;
    }
}
