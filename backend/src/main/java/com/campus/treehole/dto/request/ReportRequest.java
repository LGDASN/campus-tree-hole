package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 提交举报 —— {@code POST /reports}（3.6.2）。
 *
 * <p><b>⚠️ 本请求不含任何"举报人"字段</b>：举报人来自登录态（{@code UserContext}），
 * <b>绝不由客户端传入</b> —— 否则任何人都能伪造"某人举报了某内容"，
 * 而举报记录是治理处置的依据。
 */
@Data
public class ReportRequest {

    /**
     * 目标类型：{@code post} / {@code comment}。
     *
     * <p>⚠️ 只允许这两个值：举报目标是<b>用户产生的可审核内容</b>，
     * 不允许举报"用户"或任意 ID，否则会变成打击报复工具。
     */
    @NotBlank(message = "请指定举报对象类型")
    @Pattern(regexp = "post|comment", message = "targetType 只能是 post / comment")
    private String targetType;

    /** 目标内容 ID */
    @NotNull(message = "请指定举报对象")
    private Long targetId;

    /**
     * 举报理由编码（取值见 3.6.1）。
     *
     * <p><b>⭐ 理由决定审核优先级</b>：选"网络霸凌"和选"其他"进队列的位置完全不同。
     * 因此服务端<b>不接受未知编码</b>（会报 {@code 10001}）。
     */
    @NotBlank(message = "请选择举报理由")
    private String reasonCode;

    /**
     * 补充说明（选填，最长 500 字）。
     *
     * <p>⚠️ 上限与 {@code report.reason_detail} 列宽一致，
     * 超长必须在入口拦住 —— 否则会以数据库异常的形式失败，用户看到的是"系统繁忙"。
     */
    @Size(max = 500, message = "补充说明不能超过 500 字")
    private String reasonDetail;

    /**
     * 证据截图 URL（选填，最多 3 张）。
     *
     * <p><b>⭐ 为什么限制 3 张</b>：举报是"随手提交"的动作，
     * 让用户传十几张图会显著降低提交率；而治理真正需要的是<b>能说明问题的那一两张</b>。
     *
     * <p>⚠️ URL 由上传接口（3.5.x）产出，这里只接受路径字符串，不接受外链
     * （外链会让管理端页面加载任意第三方资源）。
     */
    @Size(max = 3, message = "证据截图最多 3 张")
    private List<@Size(max = 255, message = "证据截图地址过长") String> evidenceUrls;
}
