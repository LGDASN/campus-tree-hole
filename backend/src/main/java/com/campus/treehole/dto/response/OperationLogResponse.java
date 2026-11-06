package com.campus.treehole.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作日志列表项 —— {@code GET /admin/operation-logs}（3.11.3）。
 *
 * <hr>
 *
 * <h2>⭐⭐⭐ 快照里<b>只有结构化字段，没有内容原文</b></h2>
 *
 * <p>{@link #beforeSnapshot} / {@link #afterSnapshot} 记录的是
 * <b>变更了哪些字段</b>（如 {@code {"status":"published"}}），
 * <b>不把整篇内容抄进日志</b>。
 *
 * <p><b>为什么这条边界必须写清楚</b>：
 * {@code operation_log} 是<b>长期保留</b>的表，而帖子会按 TTL 销毁。
 * 若日志里存了正文全文，<b>内容"删了还在"</b> ——
 * 用户以为过期消失了，实际上管理员随时能在日志里读到原文。
 * <b>这与 TTL 销毁机制直接冲突，是隐私承诺的实质性破坏。</b>
 *
 * <p>本项目的写入侧（{@code Snapshotable.toSnapshotJson}）已约定只输出变更字段，
 * 本 VO 原样透传，<b>不做任何"补全原文方便排查"的事</b>。
 *
 * <h2>⭐ 本接口只读，没有"删除日志"接口</h2>
 *
 * <p>审计日志的价值就在<b>不可篡改</b>。如果管理端能删日志，
 * 日志就失去了全部意义 —— <b>滥用者第一步就是删掉自己的记录</b>。
 */
@Data
public class OperationLogResponse {

    private Long logId;

    /** 操作人 ID（审计必须有主体，所以这里保留） */
    private Long operatorId;

    /**
     * 操作人角色快照（{@code admin} / {@code auditor}）。
     *
     * <p><b>⭐ 为什么要存快照而不是实时查</b>：用户可能后来被降级或删号，
     * 但"当时他是什么角色"才是审计要回答的问题。
     */
    private String operatorRole;

    /** 操作类型（如 {@code EDIT_WORD} / {@code BLOCK_POST} / {@code EDIT_USER_STATUS}） */
    private String action;

    /** 目标类型（{@code user} / {@code post} / {@code comment} / {@code word} / {@code config} …） */
    private String targetType;

    private Long targetId;

    /** 操作理由（管理端写操作必须带，NOT NULL） */
    private String reason;

    /**
     * 变更前快照（JSON 字符串，只含变更字段）。
     *
     * <p>⚠️ 原样返回 JSON 字符串而不是解析成对象：快照的结构<b>因 action 而异</b>，
     * 强行统一成固定 DTO 会丢掉未来的扩展性。
     */
    private String beforeSnapshot;

    /** 变更后快照（JSON 字符串，只含变更字段） */
    private String afterSnapshot;

    private LocalDateTime createdAt;
}
