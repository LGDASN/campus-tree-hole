package com.campus.treehole.common.result;

import lombok.Data;

import java.util.List;
import java.util.function.Function;

/**
 * 游标分页响应结构 {@code {list, nextCursor, hasMore}}。
 *
 * <p><b>本项目为什么用游标分页而不是 page/size（《接口文档.md》1.1）：</b>
 * 首页列表按 {@code created_at} 倒序，用 page 翻页时若有新帖插入，
 * 第 2 页会出现第 1 页已看过的内容（"翻页跳动"）。游标分页以"上一页最后一条"为锚点，
 * 天然免疫此问题。代价是不能跳页 —— 信息流本来也不需要跳页。
 *
 * <p><b>注意：管理端列表仍用普通分页</b>（需要"跳到第 N 页"与总数），见 {@link PageResult}。
 *
 * @param <T> 列表元素类型
 */
@Data
public class CursorResult<T> {

    /** 当前页数据 */
    private List<T> list;

    /** 下一页游标（取本页最后一条的 ID）；hasMore=false 时为 null */
    private Long nextCursor;

    /** 是否还有下一页 */
    private Boolean hasMore;

    private CursorResult(List<T> list, Long nextCursor, Boolean hasMore) {
        this.list = list;
        this.nextCursor = nextCursor;
        this.hasMore = hasMore;
    }

    /**
     * 构造游标分页结果。
     *
     * <p><b>约定调用方式</b>：查询时多取一条（{@code size + 1}）来判断 hasMore，
     * 本方法会自动截断多余的那条，并用剩下最后一条的 ID 作为 nextCursor。
     *
     * <pre>{@code
     * // Service 层示例
     * List<FeedItemResponse> rows = postMapper.selectFeed(school, cursor, size + 1);
     * return CursorResult.of(rows, size, FeedItemResponse::getPostId);
     * }</pre>
     *
     * @param fullList 查询结果（已多取一条）
     * @param size     请求的每页条数
     * @param idGetter 从元素取 ID 的函数，用于生成 nextCursor
     */
    public static <T> CursorResult<T> of(List<T> fullList, int size, Function<T, Long> idGetter) {
        if (fullList == null || fullList.isEmpty()) {
            return new CursorResult<>(List.of(), null, false);
        }
        boolean hasMore = fullList.size() > size;
        List<T> pageList = hasMore ? fullList.subList(0, size) : fullList;
        Long nextCursor = hasMore ? idGetter.apply(pageList.get(pageList.size() - 1)) : null;
        return new CursorResult<>(pageList, nextCursor, hasMore);
    }

    /** 空结果（无需查询时直接返回） */
    public static <T> CursorResult<T> empty() {
        return new CursorResult<>(List.of(), null, false);
    }
}
