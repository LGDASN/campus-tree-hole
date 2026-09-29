package com.campus.treehole.common.result;

import lombok.Data;

import java.util.List;

/**
 * 普通分页响应结构 {@code {list, total, page, size}}。
 *
 * <p>用于<b>管理端列表</b>（敏感词库、用户列表、操作日志）—— 这些场景需要"跳到第 N 页"与总数
 * 来逐条核对，且数据变动频率低，不存在信息流的"翻页跳动"问题。
 *
 * <p>用户端信息流请用 {@link CursorResult}（见《接口文档.md》3.9.1 的说明）。
 *
 * @param <T> 列表元素类型
 */
@Data
public class PageResult<T> {

    /** 当前页数据 */
    private List<T> list;

    /** 总记录数 */
    private Long total;

    /** 当前页码（从 1 起） */
    private Integer page;

    /** 每页条数 */
    private Integer size;

    private PageResult(List<T> list, Long total, Integer page, Integer size) {
        this.list = list;
        this.total = total;
        this.page = page;
        this.size = size;
    }

    public static <T> PageResult<T> of(List<T> list, Long total, Integer page, Integer size) {
        return new PageResult<>(list, total, page, size);
    }
}
