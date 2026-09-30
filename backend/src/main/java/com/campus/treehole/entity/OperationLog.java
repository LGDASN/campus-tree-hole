package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 操作审计日志 —— 对应表 {@code operation_log}（见《数据库设计.md》第二章第 13 节）。
 *
 * <p><b>⭐⭐ 本表只增不改不删 —— 管理端不提供任何删除入口</b>（NFR-S-010）。
 *
 * <p>审计日志的价值就在<b>不可篡改</b>：如果管理端能删日志，日志就失去全部意义，
 * 因为滥用者的第一步就是删掉自己的记录。
 * 因此 {@code AdminServiceImpl} 里<b>不许出现对 operation_log 的 delete 或 update</b>。
 *
 * <p><b>⭐ 写入方式：统一走 {@code @OperationLog} 注解 + AOP 切面</b>，
 * 不许在各 Service 里手工 {@code insert}（会漏记、会不一致）。
 *
 * <p><b>⚠️ {@link #beforeSnapshot} 与 {@link #afterSnapshot} 只记录变更的字段</b>
 * （如 {@code {"status":"blocked"}}），<b>刻意不把整篇内容抄进日志</b> ——
 * 日志长期保留，若抄了内容全文，等于内容"删了还在"，与 TTL 销毁机制直接冲突。
 */
@Data
@TableName("operation_log")
public class OperationLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 操作人 ID */
    private Long operatorId;

    /** 操作人角色（留痕<b>当时</b>的角色，角色变更后历史记录不改） */
    private String operatorRole;

    /** 操作类型：BAN_USER/MUTE_USER/BLOCK_POST/LIMIT_POST/DELETE_COMMENT/EDIT_WORD/EDIT_AI_CONFIG/EDIT_PARAM */
    private String action;

    /** 目标类型：user/post/comment/word/config */
    private String targetType;

    /** 目标 ID（config 类操作可为空） */
    private Long targetId;

    /** ⭐ 操作理由（强制填写，不可为空）—— 无理由的处置等于无法追责 */
    private String reason;

    /** 变更前快照（数据库为 JSON 类型，只含变更字段） */
    private String beforeSnapshot;

    /** 变更后快照（数据库为 JSON 类型，只含变更字段） */
    private String afterSnapshot;

    private LocalDateTime createdAt;
}
