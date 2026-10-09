package com.campus.treehole.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学校白名单 —— 对应表 {@code school}（见《数据库设计.md》第二章第 14 节）。
 *
 * <p><b>⭐ 本表是"内容围墙"的配置源</b>（FR-ACC-003）：
 * 学校决定内容可见范围，是**权限模型的一部分**而不是普通文本字段。
 * 若注册时接受任意字符串，用户填"某大学"就能进入另一个学校的树洞 —— 围墙形同虚设。
 *
 * <p><b>⚠️ {@link #name} 必须与 {@code user.school} / {@code post.school} 逐字一致</b>：
 * 那两个字段存的是**名称字符串**而非外键（历史数据以名称为准）。
 * 本表负责"哪些学校可选、哪些已停用"，<b>不替代 user.school 的存储</b>。
 * 因此改名会造成历史数据断裂 —— 这是已知取舍（校内试运行，学校极少变更）。
 *
 * <p><b>⚠️ 本表没有逻辑删除字段</b>：停用用 {@link #enabled}，**永不删除**。
 * 删除会让历史 {@code user.school} 指向一个不存在的学校，语义断裂且不可恢复。
 */
@Data
@TableName("school")
public class School {

    /**
     * 主键。
     *
     * <p><b>⭐ 这个 id 会直接对外暴露</b>（{@code GET /schools} 返回的 {@code id}），
     * 前端把它当作下拉框的选中值。因此<b>不要在主键上做任何"看起来像内部实现"的假设</b>——
     * 它已经是一个对外契约。
     */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 学校名称（全局唯一，靠 {@code uk_school_name} 兜底并发） */
    private String name;

    /**
     * 是否启用（{@code 1} 启用 / {@code 0} 停用）。
     *
     * <p>停用后该校不再出现在注册选项与公开列表中，但**已注册用户不受影响**
     * （他们的 {@code user.school} 不变）—— 收口在入口，不动存量。
     */
    private Integer enabled;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
