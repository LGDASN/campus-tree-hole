package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 处置请求 —— {@code POST /audit/tasks/{id}/handle}（3.8.3）。
 *
 * <p><b>⭐⭐ {@code reasonCode} 必填，且会同步告知作者</b>（BR-033）：
 * 作者收到通知必须知道"为什么"。
 * <b>不写理由的处置是治理机制里最伤用户信任的做法</b> ——
 * 用户会认为平台在随意删帖，之后既不会申诉、也不会再认真发内容。
 */
@Data
public class AuditHandleRequest {

    /**
     * 处置结果：{@code pass} / {@code limit} / {@code block} / {@code ban}。
     *
     * <p>四档对内容状态与作者的影响见《接口文档.md》3.8.3 的映射表：
     * <ul>
     *   <li>{@code pass} —— 通过：待审内容变为可见</li>
     *   <li>{@code limit} —— 限流：内容可见但不进首页列表</li>
     *   <li>{@code block} —— 屏蔽：从所有列表移除，作者本人仍可见</li>
     *   <li>{@code ban} —— 封禁：内容屏蔽 + 账号禁言/封禁</li>
     * </ul>
     */
    @NotBlank(message = "请选择处置结果")
    @Pattern(regexp = "pass|limit|block|ban",
            message = "处置结果只能是 pass / limit / block / ban")
    private String result;

    /**
     * 理由模板编码（取值见 {@code GET /audit/reasons}，3.8.4）。
     *
     * <p>⚠️ 用编码而不是自由文本：自由文本无法统计、表述不一，
     * 且审核员会倾向于"随便填"（文档 3.8.4 的论证）。
     */
    @NotBlank(message = "请选择处置理由")
    private String reasonCode;

    /**
     * 补充说明（选填，最长 500）。
     *
     * <p>当 {@code reasonCode = other} 时应当填写 ——
     * 否则作者只收到"其他"，等于没有理由。
     */
    @Size(max = 500, message = "补充说明不能超过 500 字")
    private String reasonDetail;

    /**
     * 禁言天数 —— <b>仅 {@code result = ban} 时必填</b>。
     *
     * <p>取值 1~365；<b>{@code 0} 表示永久封禁</b>。
     *
     * <p><b>⚠️ 为什么不能只靠 Bean Validation</b>：
     * "ban 时必填、非 ban 时必须忽略"是<b>跨字段条件约束</b>，
     * 注解做不到（要么都必填、要么都不校验）。
     * 因此在 Service 层校验，见 {@code AuditServiceImpl}。
     */
    private Integer banDays;
}
