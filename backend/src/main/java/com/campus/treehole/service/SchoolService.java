package com.campus.treehole.service;

import com.campus.treehole.dto.request.SchoolCreateRequest;
import com.campus.treehole.dto.request.SchoolStatusRequest;
import com.campus.treehole.dto.response.AdminSchoolResponse;
import com.campus.treehole.dto.response.SchoolCreateResponse;
import com.campus.treehole.dto.response.SchoolResponse;

import java.util.List;

/**
 * 学校服务（《接口文档.md》3.12 学校管理）。
 *
 * <p><b>⭐ 本服务是"学校"这一概念的唯一业务出口</b>。
 * 注册校验（3.1.1）与公开列表（3.12.1）也<b>必须</b>走这里
 * （{@link #isAllowed(String)}），不能再直接读静态配置 ——
 * 否则会出现"管理端停用了某校，但注册依然能用它"这类不一致。
 *
 * <p><b>当前实现范围</b>：3.12.1 公开列表、3.12.2 管理端列表、
 * 3.12.3 新增、3.12.4 启停。
 */
public interface SchoolService {

    // ==================================================================================
    //  注册校验（3.1.1 使用）
    // ==================================================================================

    /**
     * 学校是否可用（存在且已启用）。
     *
     * <p><b>⭐ 注册时调用的就是本方法</b>，不是 {@code SchoolConfig.isAllowed} ——
     * 数据源必须唯一，否则管理端的停用操作对注册流程不生效。
     *
     * @param name 学校名称（内部会 trim 后精确比对）
     */
    boolean isAllowed(String name);

    // ==================================================================================
    //  查询
    // ==================================================================================

    /**
     * 查询**已启用**学校列表 —— 对应 {@code GET /schools}（3.12.1，公开）。
     *
     * <p>未登录可访问：注册页在拿 token 之前就要渲染学校下拉框。
     */
    List<SchoolResponse> listEnabledSchools();

    /**
     * 查询**全部**学校（含停用）—— 对应 {@code GET /admin/schools}（3.12.2，管理员）。
     *
     * <p>管理端必须能看到停用项，否则停用后就"消失"了、无法再启用回来。
     */
    List<AdminSchoolResponse> listAllSchools();

    // ==================================================================================
    //  写操作（管理端）
    // ==================================================================================

    /**
     * 新增学校 —— 对应 {@code POST /admin/schools}（3.12.3，管理员）。
     *
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10001} 名称为空/超长/已存在
     */
    SchoolCreateResponse createSchool(SchoolCreateRequest request);

    /**
     * 启用 / 停用学校 —— 对应 {@code PUT /admin/schools/{id}/status}（3.12.4，管理员）。
     *
     * <p><b>⭐⭐ 必须拦截"停用最后一所启用中的学校"</b>：
     * 白名单为空时<b>所有注册请求都会被拒</b>，而管理员往往要到用户反馈时才发现。
     * 这是本项目最容易造成"全站注册瘫痪"的误操作。
     *
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10004} 学校不存在 · {@code 10001} 不允许停用最后一所启用中的学校
     */
    void updateStatus(Long id, SchoolStatusRequest request);
}
