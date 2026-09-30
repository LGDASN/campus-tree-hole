package com.campus.treehole.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.treehole.entity.SensitiveWord;

/**
 * 敏感词库 Mapper —— 继承 MyBatis-Plus {@link BaseMapper}。
 *
 * <p><b>⭐ 热更新的版本号就来自本表的查询</b>（FR-WORD-003）：
 * <pre>{@code
 * // 版本号 = 最大更新时间 + 启用词条数。任一变化都意味着词库变了
 * String version = maxUpdatedAt + "#" + enabledCount;
 * // 定时任务每 60 秒比对，不同则重建 AC 自动机并原子替换引用
 * }</pre>
 * 用"数量 + 最大时间"而非单一时间戳，是为了覆盖<b>删除</b>词条的情况
 * （删除会让数量变化，但 MAX(updated_at) 可能不变）。
 *
 * <p><b>⭐ 构建自动机时全量加载启用词条</b>：
 * {@code selectList(new LambdaQueryWrapper<SensitiveWord>().eq(SensitiveWord::getEnabled, true))}
 * —— 数量在万级以内，全量加载进内存后匹配复杂度与词库规模无关，这是 AC 自动机的价值所在。
 *
 * <p><b>⚠️ 写入 regex 类型词条前必须试编译</b>（在 Service 层做）：
 * <pre>{@code
 * if ("regex".equals(word.getMatchType())) {
 *     try {
 *         Pattern.compile(word.getWord());
 *     } catch (PatternSyntaxException e) {
 *         throw new BizException(ErrorCode.PARAM_ERROR, "正则表达式非法：" + e.getDescription());
 *     }
 * }
 * }</pre>
 * 不校验的后果：一个非法正则会让<b>整个词库加载失败</b>，全站内容检测随之瘫痪。
 */
public interface SensitiveWordMapper extends BaseMapper<SensitiveWord> {
}
