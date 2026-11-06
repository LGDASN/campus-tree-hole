package com.campus.treehole.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 全部标记已读的结果 —— {@code PUT /notifications/read-all}（3.7.4）。
 *
 * <p><b>⭐ 为什么要返回 {@code updatedCount}</b>：前端可据此提示「已清理 3 条未读」，
 * 给用户明确的完成感。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NotificationReadAllResponse {

    /** 本次被标记为已读的条数 */
    private Integer updatedCount;
}