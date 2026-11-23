package com.campus.treehole.service;

import com.campus.treehole.common.result.CursorResult;
import com.campus.treehole.dto.request.ChangePasswordRequest;
import com.campus.treehole.dto.request.PrivacySettingRequest;
import com.campus.treehole.dto.response.FeedItemResponse;
import com.campus.treehole.dto.response.MyCommentItemResponse;
import com.campus.treehole.dto.response.MyPostItemResponse;
import com.campus.treehole.dto.response.UserInfoResponse;

/**
 * 用户个人中心服务（《接口文档.md》3.1 的 {@code /user/*} 部分）。
 *
 * <p><b>职责边界（《项目结构文档.md》2.2）</b>：Controller 只做参数接收与返回，
 * 业务规则全在本层；本层抛 {@code BizException}，Controller 不写 try-catch。
 *
 * <p><b>当前实现范围</b>：当前用户信息 3.1.4、修改密码 3.1.5。
 * 我的树洞 / 我的评论 / 我的收藏 / 隐私设置将在后续任务中补充。
 */
public interface UserService {

    /**
     * 当前用户信息 —— 对应 {@code GET /user/me}（3.1.4）。
     *
     * <p><b>用户身份从 {@code UserContext} 取，不由 Controller 传参</b>：
     * 这样"只能查自己"成为实现的固有性质，而不是依赖调用方自觉 ——
     * 接口天然不存在"查别人"的可能。
     *
     * @return 基本资料（含脱敏手机号）+ 三类内容计数
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10002} 未登录 · {@code 10004} token 有效但用户已被删除（账号注销等边界情形）
     */
    UserInfoResponse getCurrentUser();

    /**
     * 修改密码 —— 对应 {@code PUT /user/password}（3.1.5）。
     *
     * <p><b>⭐ 必须验证原密码</b>：这是本接口的安全核心。若不验原密码，
     * 任何拿到有效 token 的人（例如借用未锁屏手机、或 token 被 XSS 窃取）
     * 都能直接改密码并<strong>永久占据账号</strong> —— 而验证原密码后，
     * 攻击者至少还需要知道当前密码。
     *
     * <p><b>⚠️ 改密后不强制下线（本项目明确取舍，非遗漏）</b>：
     * JWT 无状态，强制下线需要维护"用户级 token 版本号"并在每次鉴权时比对，
     * 属于为一把钥匙换掉整栋楼的锁。取舍理由见《接口文档.md》3.1.5 的设计思路。
     *
     * @param request 原密码 + 新密码
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10005} 原密码错误 · {@code 10001} 新密码与原密码相同 ·
     *         {@code 10002} 未登录 · {@code 10004} 用户已不存在
     */
    void changePassword(ChangePasswordRequest request);

    /**
     * 我的树洞 —— 对应 {@code GET /user/posts}（3.1.6）。
     *
     * <p><b>⭐ 为什么必须两步查询</b>：{@code post} 表没有 {@code user_id}，
     * 只存 {@code anonymous_identity_id}（《数据库设计.md》第五章第 1 条）。
     * 所以要先查身份、再查帖子。<b>刻意不写 JOIN</b> ——
     * 两步查询让"身份表被访问"这件事在代码里显式可见，便于后续审计
     * "谁在什么场景读了身份表"。多一次查询换来的可审计性，对本项目是划算的。
     *
     * <p><b>⭐ 作者能看到自己的全部内容</b>：包括 {@code pending}（待审）与
     * {@code blocked}（已屏蔽）。否则用户会认为"我的帖子凭空消失了"，
     * 反而引发申诉与投诉。
     *
     * <p><b>⚠️ 过滤条件必须与 3.1.4 的 {@code postCount} 完全一致</b>
     * （同样要 {@code post_id IS NOT NULL}），否则会出现
     * "计数显示 3 条、点进去只有 2 条"这类用户一眼就能发现的问题。
     *
     * @param status 按状态筛选（{@code PostStatus} 的 code）；为 null 表示返回全部
     * @param cursor 游标（上一页最后一条的帖子 ID）；首页传 null
     * @param size   每页条数
     * @return 游标分页结果
     */
    CursorResult<MyPostItemResponse> getMyPosts(String status, Long cursor, Integer size);

    /**
     * 我的评论 —— 对应 {@code GET /user/comments}（3.1.7）。
     *
     * <p><b>⭐⭐ 每条必须附带所属帖子的摘要</b>：评论脱离上下文没有意义 ——
     * 用户看到「抱抱，期末周大家都这样」想不起是在回哪个帖。
     * 若只返回 {@code postId}，前端要为每条评论再发一次请求，<b>这是典型的 N+1</b>。
     *
     * <p><b>⭐ 与 3.1.6 同样的两步查询</b>：{@code comment} 表也只存
     * {@code anonymous_identity_id}，先查身份、再查评论、最后批量取帖子摘要
     * （<b>三次查询，与列表长度无关</b>）。
     *
     * @param cursor 游标（上一页最后一条的评论 ID）；首页传 null
     * @param size   每页条数
     * @return 游标分页结果
     */
    CursorResult<MyCommentItemResponse> getMyComments(Long cursor, Integer size);

    /**
     * 我的收藏 —— 对应 {@code GET /user/favorites}（3.1.8）。
     *
     * <p><b>⭐⭐⭐ 游标必须是 {@code like_record.id}，不是 {@code post.id}</b>：
     * 用户的心理预期是"<b>最近收藏的排前面</b>"，所以排序依据取自收藏记录。
     * 若用 {@code post.id} 作游标，"收藏时间顺序"与"游标顺序"不一致，
     * <b>翻页会重复或漏项</b>—— 而这种 bug 极难发现（只在翻页时出现）。
     *
     * <p><b>⭐⭐ 必须过滤掉不可见的帖子</b>：收藏后原帖被销毁 / 屏蔽 / 删除的，
     * <b>不应出现在收藏列表</b>。否则用户点进去看到空白页。
     *
     * @param cursor 游标（上一页最后一条的**收藏记录** ID）；首页传 null
     * @param size   每页条数
     * @return 游标分页结果（帖子卡片结构，与首页 3.4.4 一致）
     */
    CursorResult<FeedItemResponse> getMyFavorites(Long cursor, Integer size);

    /** 我点赞的帖子 —— {@code GET /user/liked}（3.1.11，与收藏共用一套实现） */
    CursorResult<FeedItemResponse> getMyLikedPosts(Long cursor, Integer size);

    /**
     * 隐私与通知偏好设置 —— 对应 {@code PUT /user/privacy}（3.1.9）。
     *
     * <p><b>⭐ 审核类通知不可关闭（{@code FR-NOTI-005}）</b>：
     * {@code request.auditNotify} 传 {@code false} 也会被忽略 ——
     * 审核结果直接关系用户内容是否可见，<b>属于必要告知，不是营销信息</b>。
     * 若允许关闭，用户会遇到"帖子莫名不见了但没收到任何通知"的情形。
     *
     * <p><b>⭐ 部分更新语义</b>：请求中未出现的字段（{@code null}）保持原值不变，
     * 而不是被重置为默认值。理由见实现类的说明。
     *
     * @param request 三个可选开关（点赞/收藏/评论）+ 一个恒真的审核通知开关
     * @throws com.campus.treehole.common.exception.BizException
     *         {@code 10002} 未登录 · {@code 10004} 用户已不存在
     */
    void updatePrivacy(PrivacySettingRequest request);
}
