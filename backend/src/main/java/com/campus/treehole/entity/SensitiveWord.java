package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 敏感词库 —— 对应表 {@code sensitive_word}（见《数据库设计.md》第二章第 9 节）。
 *
 * <p><b>⭐ 热更新机制（FR-WORD-003）</b>：
 * 词库全量加载到内存构建 AC 自动机，定时任务每 60 秒比对版本号
 * （{@code MAX(updated_at) + COUNT(*)}），有变化则<b>重建自动机并原子替换引用</b>，
 * 因此增删改词条<b>不需要重启服务</b>。
 *
 * <p><b>⚠️ 写入词条时必须做的一项校验</b>：当 {@link #matchType} 为 {@code regex} 时，
 * <b>必须先 {@code Pattern.compile()} 试编译</b>再落库 ——
 * 一个非法正则会让整个词库加载失败，进而导致全站内容检测瘫痪。
 * 校验失败应返回 {@code 10001}。
 *
 * <p><b>⚠️ 涉政词库不入 git 仓库</b>：{@code seed.sql} 只放演示用弱违规词，
 * 真实涉政词由运营在管理端维护。
 */
@Data
@TableName("sensitive_word")
public class SensitiveWord {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 词条内容（matchType=regex 时存正则表达式） */
    private String word;

    /** 匹配方式：exact 精确 / contains 包含 / regex 正则 */
    private String matchType;

    /** 分类 —— 见 {@code WordCategory}（politics/porn/abuse/ad/privacy/self_harm/other） */
    private String category;

    /** 命中动作 —— 见 {@code WordAction}（log/replace/intercept/reject）。
     *  <b>⚠️ intercept 必须返回 code=0</b>（受理成功、等待审核），详见该枚举注释 */
    private String action;

    /** 是否启用（0=不参与匹配，用于"先观察再启用"的词条） */
    private Boolean enabled;

    /** 累计命中次数（词库优化依据：长期 0 命中的词可考虑清理） */
    private Long hitCount;

    /** 备注（为什么加这个词 —— 半年后的维护者会感谢你） */
    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
