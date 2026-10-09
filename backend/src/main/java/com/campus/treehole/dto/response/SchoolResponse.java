package com.campus.treehole.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 学校列表项 —— 对应 {@code GET /schools}（《接口文档.md》3.12.1）。
 *
 * <p><b>⭐ 为什么是对象而不是字符串</b>：返回 {@code [{id, name}]} 而不是
 * {@code ["演示大学"]}，是为了<b>给实体化预留 {@code id}</b>。
 * 前端 {@code el-select} 用 {@code value=id} / {@code label=name} 即可。
 *
 * <p><b>返回对象数组这个决定已被证明是对的</b>：阶段二把学校从
 * {@code application.yml} 静态配置迁到 {@code school} 表（第 14 张）时，
 * 只改了 {@code id} 的来源，<b>本类结构与接口响应一个字都没改，前端也不用返工</b>。
 * （当时若返回字符串数组，前端就要重写下拉框的取值逻辑。）
 *
 * <p><b>⚠️ 关于 {@link #id} 的口径</b>：它就是 {@code school} 表的<b>主键</b>
 * （{@code BIGINT UNSIGNED} 转成 {@code Integer}）。
 * <b>不是</b>"配置顺序的 1-based 序号"，也<b>不保证</b>从 1 开始连续 ——
 * 管理端停用某校后其 id 会从列表中消失（留下空洞），新增学校会拿到更大的 id。
 * 因此<b>任何一方都不得对具体数值做假设</b>（详见字段注释）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SchoolResponse {

    /**
     * 学校标识 —— 对应 {@code school.id}（数据库主键）。
     *
     * <p><b>⭐ 契约要求</b>：前端<b>只应把它当作"选中值"原样回传</b>，
     * 不要对具体数值做任何假设 ——
     * <b>不保证从 1 开始、不保证连续、不保证等于列表下标 +1</b>。
     * 管理端停用一所学校后，列表里就会出现 id 空洞（这是正常的，
     * 因为"停用项不返回"与"id 重新编号"是两件事，后者会让历史数据对不上）。
     * 因此只能依赖两条：① id 唯一；② 同一所学校每次拿到的 id 相同（稳定）。
     */
    private Integer id;

    /** 学校名称（注册时存进 {@code user.school}，也是内容围墙的比对依据） */
    private String name;
}
