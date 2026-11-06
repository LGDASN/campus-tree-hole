package com.campus.treehole.config;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置 —— 目前只做一件事：<b>启用分页插件</b>。
 *
 * <hr>
 *
 * <h2>⭐⭐ 为什么这个类必须存在（否则分页会"静默失效"）</h2>
 *
 * <p>MyBatis-Plus 的 {@code selectPage(...)} <b>不会自动分页</b> ——
 * 分页能力来自 {@link PaginationInnerInterceptor}，
 * 只有在拦截器注册后，它才会在 SQL 后面追加 {@code LIMIT}。
 *
 * <p><b>⚠️ 未注册拦截器时的行为极其隐蔽</b>：{@code selectPage} <b>不报错、不告警</b>，
 * 而是<b>把全部行都查出来</b>返回给你。表现为：
 * <ul>
 *   <li>{@code total} 等于全表行数，看起来"正常"</li>
 *   <li>{@code list} 里是<b>所有数据</b>，而不是请求的那一页</li>
 *   <li>接口返回 {@code code=0}，前端也照常渲染 —— <b>只是"每页 20 条"变成了"每次全量"</b></li>
 * </ul>
 * 数据量小的时候完全看不出来；<b>等词库/日志涨到几万行才暴露成"接口越来越慢"</b>，
 * 而那时很难联想到是分页插件没配。
 *
 * <p>本项目在实现词库管理（3.9.1）时<b>实际踩到了</b>这个坑：
 * 请求 {@code size=5} 却返回了全量词条。
 * 因此本类不是"顺手加的配置"，而是<b>管理端列表能正常工作的前提</b>。
 *
 * <hr>
 *
 * <h2>⭐ 为什么设 {@code maxLimit}</h2>
 *
 * <p>{@code maxLimit} 是<b>兜底保险</b>：即使某个接口传了 {@code size=100000}，
 * 拦截器也会把它压到该上限。
 * 管理端列表虽已在上层校验 {@code size ≤ 100}，
 * 但<b>分页插件是全局的</b> —— 将来任何一处忘了校验，这里还能兜住，
 * 避免一次恶意/误传的大 size 把整表数据拉进内存。
 */
@Configuration
public class MybatisPlusConfig {

    /**
     * 单页最大条数的兜底上限。
     *
     * <p>取值 500 而不是 100：各接口自己的业务上限更严（如词库列表 100），
     * 这里只负责拦住"明显失控"的请求。
     */
    private static final long MAX_LIMIT = 500L;

    /**
     * MyBatis-Plus 插件链。
     *
     * <p><b>⭐ 顺序说明</b>：官方要求"分页插件放在最后"，
     * 因为其它内部拦截器（如多租户、数据权限）可能改写 SQL，
     * 分页必须作用在<b>最终要执行的 SQL</b> 上。
     * 本项目暂未使用其它内部拦截器，仍按官方建议保留这个顺序，
     * 避免将来新增插件时踩坑。
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();

        PaginationInnerInterceptor pagination = new PaginationInnerInterceptor(DbType.MYSQL);
        // ⭐ 兜底上限：见类注释
        pagination.setMaxLimit(MAX_LIMIT);
        // ⭐ 页码超出总页数时返回空列表，而不是"回到第一页"——
        //    前者语义正确（你要的那页确实没有数据），
        //    后者会让前端误以为"还有数据"从而一直翻下去。
        pagination.setOverflow(false);

        interceptor.addInnerInterceptor(pagination);
        return interceptor;
    }
}
