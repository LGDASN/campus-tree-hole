package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增 / 修改敏感词请求 —— 对应 {@code POST /words}（3.9.2）与 {@code PUT /words/{id}}（3.9.3）。
 *
 * <p><b>⭐ 两个接口共用一个请求体</b>：字段完全一致，差别只在
 * 「新增要求全填、修改允许只传要改的字段」。
 *
 * <hr>
 *
 * <h2>⭐⭐ 关于 {@code remark}：文档标「选填」，本实现收紧为「必填」（一处有意偏差）</h2>
 *
 * <p>《接口文档.md》3.9.2 把 {@code remark} 标为<b>否（选填）</b>，
 * 但紧接着又写：「<b>{@code remark} 字段建议必填</b>……
 * <b>没有备注的词库会变成不敢删也不敢改的黑箱</b>」。
 *
 * <p>本实现把它设为<b>必填</b>，有两个具体原因：
 * <ol>
 *   <li><b>审计日志的 {@code reason} 是 NOT NULL</b>：管理端写操作必须留理由
 *       （《项目结构文档.md》硬约束）。词库变更的理由天然就是 {@code remark} ——
 *       若它为空，{@code operation_log} 的插入会失败，
 *       而<b>失败是被吞掉的</b>，表现为「这次变更没有审计记录」，且<b>没人会发现</b></li>
 *   <li>文档自己已经说明「没有备注的词库会变成黑箱」——
 *       <b>允许为空等于默许制造黑箱</b></li>
 * </ol>
 *
 * <p><b>⚠️ 这是与文档的一处主动偏差，已如实记录在《接口文档.md》3.9.2。</b>
 * 若要恢复成选填，必须同时解决审计理由的来源问题
 * （例如在请求体里单独加 {@code reason} 字段）。
 *
 * <hr>
 *
 * <h2>⚠️ 修改时「没传」与「传 false」的区分</h2>
 *
 * <p>修改接口用 {@code null} 表示<b>不修改该字段</b>（部分更新语义）。
 * 因此 {@code enabled} 必须用包装类型 {@code Boolean}——
 * 若声明成原始类型 {@code boolean}，{@code false} 与「没传」无法区分，
 * 管理员只想改分类却会顺手把词条停用。
 */
@Data
public class WordSaveRequest {

    /**
     * 词条内容（最长 128）。
     *
     * <p><b>⭐⭐ {@code matchType = regex} 时必须是合法正则</b>：
     * 服务端会先 {@code Pattern.compile()} 试编译，失败返回 {@code 10001}。
     * 这不是善意校验 —— 非法正则会<b>在重建自动机时抛异常，
     * 导致整个词库加载失败、全站内容检测瘫痪</b>。
     * 一个错误的词条能废掉整套治理能力，所以这条校验是硬性的。
     */
    @NotBlank(message = "请输入词条内容")
    @Size(max = 128, message = "词条内容不能超过 128 字")
    private String word;

    /**
     * 匹配方式：{@code exact} / {@code contains} / {@code regex}。
     *
     * <p>{@code exact} = 整段等于该词；{@code contains} = 文本包含该词；
     * {@code regex} = 正则匹配（用于「一长串数字」这类无法用词表达的形态）。
     */
    @NotBlank(message = "请选择匹配方式")
    @Pattern(regexp = "exact|contains|regex", message = "匹配方式只能是 exact / contains / regex")
    private String matchType;

    /** 分类（取值见《接口文档.md》1.4：politics / porn / abuse / ad / privacy / self_harm / other） */
    @NotBlank(message = "请选择分类")
    private String category;

    /** 命中动作（log / replace / intercept / reject），严重度递增 */
    @NotBlank(message = "请选择命中动作")
    private String action;

    /**
     * 是否启用。{@code null} 表示不修改（新增时默认 {@code true}）。
     *
     * <p>用包装类型而非原始类型：见类注释的「没传与传 false」说明。
     */
    private Boolean enabled;

    /**
     * 备注 —— <b>为什么加这个词</b>（同时作为操作日志的理由）。
     *
     * <p>见类注释：文档标选填，本实现收紧为必填。
     */
    @NotBlank(message = "请填写备注（说明为什么加这个词）")
    @Size(max = 255, message = "备注不能超过 255 字")
    private String remark;
}
