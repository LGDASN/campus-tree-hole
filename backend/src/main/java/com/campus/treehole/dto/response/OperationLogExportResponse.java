package com.campus.treehole.dto.response;

import lombok.Data;

/**
 * 操作日志导出结果 —— {@code GET /admin/operation-logs/export}。
 *
 * <p><b>⭐ 为什么返回 CSV 文本而不是流式下载</b>：
 * ① 前端唯一 axios 实例的响应拦截统一解包 {@code {code, data}}，
 * 直接下发二进制会让拦截器需要特判，容易把一个简单功能做成"某些环境下载到空文件"；
 * ② 导出量有上限（见 {@link #truncated}），文本体积可控；
 * ③ 审计导出必须与筛选条件一致，由后端统一生成比前端拼更可信。
 *
 * <p><b>⚠️ 导出不是"绕开日志只读"</b>：导出只读、不写库、不提供任何删除入口。
 */
@Data
public class OperationLogExportResponse {

    /** 建议文件名（含时间戳，避免多次导出互相覆盖） */
    private String fileName;

    /** CSV 文本（带 UTF-8 BOM，Excel 直接打开不乱码） */
    private String content;

    /** 本次筛选条件下匹配的总条数 */
    private Long total;

    /** 实际导出的行数 */
    private Integer exported;

    /** 是否因为超过单次上限而被截断（true 时页面需提示"请缩小时间范围"） */
    private Boolean truncated;
}
