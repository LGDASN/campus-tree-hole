package com.campus.treehole.service;

import com.campus.treehole.dto.response.SchoolResponse;

import java.util.List;

/**
 * 学校服务（《接口文档.md》3.12 学校管理）。
 *
 * <p><b>职责边界</b>：本服务是"学校"这一概念的<b>唯一业务出口</b>。
 * 注册校验（3.1.1）走 {@code SchoolConfig.isAllowed}，
 * 而对外提供列表 / 增删改则走本服务 —— 两者都读同一份数据源，
 * 避免出现"注册能选但列表没有"这类不一致。
 *
 * <p><b>当前实现范围</b>：查询已启用学校列表 3.12.1。
 * 管理端的新增 / 启停（3.12.3、3.12.4）在后续任务中补充。
 */
public interface SchoolService {

    /**
     * 查询已启用学校列表 —— 对应 {@code GET /schools}（3.12.1）。
     *
     * <p><b>⭐ 本接口必须能被匿名访问</b>：注册发生在"还没有 token"的阶段，
     * 若要求登录则注册页无法渲染学校下拉框。
     * 因此 Controller 上<b>不标任何三级鉴权注解</b> ——
     * {@code AuthInterceptor} 对没有注解的方法会自动放行，无需在排除清单里加例外。
     *
     * @return 学校列表（含 id 与名称），当前阶段来自静态配置
     */
    List<SchoolResponse> listEnabledSchools();
}
