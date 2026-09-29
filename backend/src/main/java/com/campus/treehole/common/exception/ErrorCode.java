package com.campus.treehole.common.exception;

import lombok.Getter;

/**
 * 错误码枚举 —— 与《接口文档.md》1.3 节一一对应。
 *
 * <p><b>硬性规则（《开发流程文档.md》4.2）：新增错误码必须先改《接口文档.md》1.3 节，
 * 再改本枚举。业务代码里不许直接写数字码值，一律引用本枚举。</b>
 *
 * <p>编码规律：{@code 0} 成功 / {@code 1xxxx} 身份、权限、资源相关 / {@code 2xxxx} 业务规则相关 / {@code 500} 兜底。
 */
@Getter
public enum ErrorCode {

    // ==================== 成功 ====================
    SUCCESS(0, "success"),

    // ==================== 1xxxx：参数、身份、权限、资源 ====================
    /** 字段缺失/超长、格式非法（@Valid 校验）、唯一索引冲突兜底 */
    PARAM_ERROR(10001, "参数错误"),
    /** 未携带 token、token 过期或伪造 */
    UNAUTHORIZED(10002, "未登录或登录已失效"),
    /** 访问他人数据、非审核员/管理员调用管理接口 */
    FORBIDDEN(10003, "无权限操作"),
    /** 帖子/评论/举报等 ID 查无记录 */
    NOT_FOUND(10004, "内容不存在"),
    /** 登录时手机号不存在或密码错误（统一返回，防账号枚举） */
    LOGIN_FAILED(10005, "手机号或密码错误"),
    /** 封禁账号登录（密码校验通过后判定，不提前暴露状态） */
    ACCOUNT_BANNED(10006, "账号已被封禁"),
    /** 被禁言的用户尝试发帖/评论 */
    ACCOUNT_MUTED(10007, "账号已被禁言"),

    // ==================== 2xxxx：业务规则 ====================
    /** 发帖/评论/举报超过频率限制（BR-015、BR-044） */
    RATE_LIMITED(20001, "操作过于频繁，请稍后再试"),
    /** 对已销毁/已屏蔽的内容做互动或编辑 */
    CONTENT_STATUS_INVALID(20002, "内容当前状态不支持该操作"),
    /** 待审内容不可编辑、不可互动 */
    CONTENT_AUDITING(20003, "内容审核中，暂不可操作"),
    /** 重复点赞/收藏/举报（唯一索引兜底） */
    DUPLICATE_OPERATION(20004, "请勿重复操作"),
    /** EXIF 剥离失败、MIME 校验不通过、超过大小限制 */
    IMAGE_PROCESS_FAILED(20005, "图片处理失败"),
    /** 两人同时处置同一审核任务（乐观锁冲突） */
    AUDIT_TASK_HANDLED(20006, "该审核任务已被处理"),
    /** AI 识别/回复调用失败（仅记录，接口仍返回成功） */
    AI_SERVICE_UNAVAILABLE(20007, "AI 服务暂不可用"),

    // ==================== 兜底 ====================
    /** 仅未知异常时出现，不承诺语义 */
    SYSTEM_ERROR(500, "系统繁忙，请稍后再试");

    private final Integer code;
    private final String message;

    ErrorCode(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
