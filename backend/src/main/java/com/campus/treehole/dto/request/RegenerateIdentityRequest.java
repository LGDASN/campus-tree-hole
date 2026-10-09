package com.campus.treehole.dto.request;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 换一个匿名昵称请求 —— 对应 {@code POST /anonymous/identity/regenerate}（《接口文档.md》3.3.2）。
 *
 * <p><b>所有字段都是可选的</b>，且请求体本身也可以不传
 * （Controller 用 {@code @RequestBody(required = false)} 接收空请求体）。
 */
@Data
public class RegenerateIdentityRequest {

    /**
     * 帖子 ID；发布新帖时不传。
     *
     * <p><b>⚠️ 本期本字段不参与"贴内避重名"</b>：候选身份不落库，
     * 无法查 {@code uk_post_name}。真正的贴内避重名发生在发帖落库时
     * （{@code AuthService.getOrCreateIdentity} 的规则 ③）。
     * 保留该字段是为了前端调用时语义完整，以及阶段三接入落库逻辑时不用改契约。
     */
    private Long postId;

    /** 作用域，默认 {@code post} */
    private String scope;

    /**
     * 希望排除的昵称（通常是前端当前显示的那一个）。
     *
     * <p><b>⭐ 为什么由前端传</b>：候选身份未落库，服务端不知道用户当前看到的是哪个昵称。
     * 由前端带上当前值，服务端生成时排除它 ——
     * 避免"点了换一个结果没变"的糟糕体验。
     *
     * <p>限制长度是为了防止有人塞超长字符串进来（本字段会参与字符串比较）。
     */
    @Size(max = 64, message = "exclude 过长")
    private String exclude;
}
