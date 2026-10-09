package com.campus.treehole.dto.response;

import com.campus.treehole.common.aspect.OperationLogAspect;
import lombok.Data;

/**
 * 管理端学校列表项 —— 对应 {@code GET /admin/schools}（《接口文档.md》3.12.2）。
 *
 * <p><b>⭐ 与公开接口 {@link SchoolResponse} 的差异</b>：本类多了三个字段 ——
 * <ul>
 *   <li>{@link #enabled} —— <b>管理端必须看到停用的学校</b>，
 *       否则停用后它就"消失"了，无法再启用回来</li>
 *   <li>{@link #userCount} / {@link #postCount} —— <b>停用前的影响评估</b>：
 *       管理员在停用某校前应知道有多少用户与内容受影响</li>
 * </ul>
 * 公开接口{@link SchoolResponse 不返回}停用项与统计数 ——
 * 注册页不需要这些，多返回只会扩大信息暴露面。
 */
@Data
public class AdminSchoolResponse {

    private Long id;

    private String name;

    /** 是否启用。管理端要能看到 {@code false} 的项（否则停用后无法启用回来） */
    private Boolean enabled;

    /**
     * 该校已注册用户数。
     *
     * <p><b>⚠️ 只作提示，不阻止停用</b>：本项目是校内试运行、学校数极少，
     * 不需要"有数据就不许停用"这类复杂约束。
     */
    private Long userCount;

    /** 该校帖子数（同上，仅作提示） */
    private Long postCount;
}
