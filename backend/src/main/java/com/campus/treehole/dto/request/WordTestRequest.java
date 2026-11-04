package com.campus.treehole.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 词条匹配测试请求 —— 对应 {@code POST /words/test}（3.9.5）。
 *
 * <p><b>⭐ 这个接口为什么值得单独存在</b>：词库的效果取决于
 * 「归一化 + 自动机 + 拼音」三者协同，而这些步骤都是<b>不可见</b>的。
 * 没有这个接口，管理员改完词库只能"发一条真帖子试试"——
 * 既慢（要发帖、可能被拦、要删帖），又<b>看不到为什么</b>。
 *
 * <p>本接口把中间过程摊开：归一化后的文本、命中了哪条词、什么动作、什么位置。
 */
@Data
public class WordTestRequest {

    /**
     * 待测试文本，最长 2000 字。
     *
     * <p><b>⚠️ 上限与帖子正文一致（2000）</b>：管理员的真实诉求是
     * "拿一段真实内容试试会不会被拦"，因此上限必须覆盖真实内容的长度 ——
     * 若限制成 200 字，最有价值的场景（长文本里夹杂变体）就测不了。
     */
    @NotBlank(message = "请输入待测试文本")
    @Size(max = 2000, message = "待测试文本不能超过 2000 字")
    private String text;
}
