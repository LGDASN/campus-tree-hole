package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 举报 —— 对应表 {@code report}（见《数据库设计.md》第二章第 7 节）。
 *
 * <p><b>⭐ 两条不可违反的约束</b>：
 *
 * <p><b>① {@link #reporterId} 是敏感字段</b> —— <b>绝不在任何接口返回给被举报方</b>。
 * 举报人一旦可能被识别，就没人敢举报了，整个治理体系随之失效。
 *
 * <p><b>② 防重复举报靠唯一索引</b> {@code uk_reporter_target(reporter_id, target_type, target_id)}。
 * 若不加此约束，一个用户狂点举报就能把任意内容顶上 {@code urgent} 优先级 ——
 * 这是最容易被滥用的机制。
 *
 * <p><b>⭐ 多来源合并的写法（反面示例要记住）</b>：
 * 5 人举报同一帖子时应<b>只增 {@code post.report_count}，不新建 5 个 {@code audit_task}</b>。
 * 实现方式是"插入审核任务时靠 {@code uk_target_source} 冲突 → 捕获异常 → 只加计数"，
 * <b>不是</b>"先 SELECT 查有没有待处理任务，没有就 INSERT"——
 * 后者在并发下必然产生重复任务（见 T-REPORT-002）。
 */
@Data
@TableName("report")
public class Report {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** ⭐ 举报人 ID（敏感字段，接口绝不返回给被举报方） */
    private Long reporterId;

    /** 目标类型：post 帖子 / comment 评论 */
    private String targetType;

    /** 目标 ID */
    private Long targetId;

    /** 举报理由 —— 见 {@code ReportReason}（abuse/bullying/porn/ad/rumor/politics/privacy/self_harm/other） */
    private String reasonCode;

    /** 补充说明（≤500 字） */
    private String reasonDetail;

    /** 证据截图 URL 列表（数据库为 JSON 类型） */
    private String evidenceUrls;

    /** 状态 —— 见 {@code ReportStatus}（pending/processing/valid/invalid/duplicate） */
    private String status;

    /** 处理人 ID（管理员） */
    private Long handlerId;

    /** 处理结论（同步告知举报人，但不含被举报方隐私细节） */
    private String handleResult;

    /** 处理时间 */
    private LocalDateTime handledAt;

    private LocalDateTime createdAt;
}
