package com.campus.treehole.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 学校列表项 —— 对应 {@code GET /schools}（《接口文档.md》3.12.1）。
 *
 * <p><b>⭐ 为什么是对象而不是字符串</b>：返回 {@code [{id, name}]} 而不是
 * {@code ["演示大学"]}，是为了<b>给将来的实体化预留 {@code id}</b>。
 * 前端 {@code el-select} 用 {@code value=id} / {@code label=name} 即可。
 *
 * <p><b>现在就返回字符串数组，将来改成实体表时会让前端返工</b> ——
 * 而返回对象数组的成本只是多两个字段。
 *
 * <p><b>⚠️ 当前 {@link #id} 不是数据库主键</b>：学校还来自 {@code application.yml}
 * 的静态配置，没有独立数据表，id 是"配置顺序的 1-based 稳定序号"
 * （见 {@code SchoolConfig.idOf}）。待 {@code school} 表建好后改为真实主键，
 * <b>本类的结构与接口响应都不用变</b>。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SchoolResponse {

    /**
     * 学校标识。
     *
     * <p>当前为配置顺序序号（1-based）；建表后为真实主键。
     * <b>前端只应把它当作"选中值"回传，不要对具体数值做任何假设。</b>
     */
    private Integer id;

    /** 学校名称（注册时存进 {@code user.school}，也是内容围墙的比对依据） */
    private String name;
}
