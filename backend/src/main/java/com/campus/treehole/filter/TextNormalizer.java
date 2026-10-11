package com.campus.treehole.filter;

import java.util.ArrayList;
import java.util.List;

/**
 * 变体归一化 —— 把用户可能用来绕过检测的写法收敛成标准形式（《开发流程文档.md》5.3）。
 *
 * <p><b>执行顺序（不可变）</b>：
 * <pre>
 *   ① 全角 → 半角
 *   ② 去除间隔符号（* . - _ 空格 以及夹在中间的数字）
 *   ③ 转小写
 *   ④ 拼音转换（在 WordFilterContext 侧另做，见该类说明）
 * </pre>
 *
 * <p><b>⭐⭐ 本类最关键的设计：下标映射（indexMap）</b>
 *
 * <p>仅仅"归一化后能匹配上"是不够的 —— 命中 {@code replace} 级词条时，
 * 我们还要**把原文里的那一段替换成 `*`**。而归一化会删除字符
 * （{@code 傻*逼} → {@code 傻逼}），归一化文本的下标与原文下标**不再一一对应**。
 *
 * <p>若直接用归一化下标去原文里截取，会出现两类错误：
 * <ul>
 *   <li><b>替换错位</b>：把 {@code 傻*逼} 里的 {@code *逼} 替换掉，留下 {@code 傻}</li>
 *   <li><b>越界</b>：归一化后更短，下标可能超出原文长度</li>
 * </ul>
 *
 * <p>因此本类在归一化的同时记录 {@code indexMap[i] = 归一化第 i 个字符在原文中的下标}，
 * 替换时通过它还原原文区间。<b>这是"能检测"与"能正确处置"之间的必要一步。</b>
 *
 * <p><b>⚠️ 归一化只用于"检测"，不用于"存储"</b>：
 * 落库的正文永远是用户原文（除了被 `*` 替换的部分），
 * 否则用户会看到自己的文字被系统改得面目全非。
 *
 * <p><b>⚠️ 有意的范围收窄</b>：本项目只做上述几类变体，
 * <b>不做形近字与火星文</b>（工作量与收益不成比例，答辩时如实说明）。
 */
public final class TextNormalizer {

    private TextNormalizer() {
    }

    /**
     * 归一化结果。
     *
     * @param normalized 归一化后的文本（AC 自动机在这上面匹配）
     * @param indexMap   长度与 {@code normalized} 相同；{@code indexMap[i]} 是
     *                   归一化第 {@code i} 个字符在**原文**中的下标
     */
    public record Normalized(String normalized, int[] indexMap) {

        /** 归一化文本是否为空 */
        public boolean isEmpty() {
            return normalized == null || normalized.isEmpty();
        }

        /**
         * 把归一化文本上的区间 {@code [start, end)} 映射回原文区间。
         *
         * @return 长度 2 的数组 {@code [originalStart, originalEnd)}；
         *         区间无效时返回 {@code null}
         */
        public int[] toOriginalRange(int start, int end) {
            if (indexMap == null || indexMap.length == 0) {
                return null;
            }
            // 容忍越界：越界时判为无效而不是抛异常 ——
            // 替换失败最多是"少替换一个字符"，抛异常却会让整次发帖失败
            if (start < 0 || end > indexMap.length || start >= end) {
                return null;
            }
            int originalStart = indexMap[start];
            // end 是开区间，取「最后一个命中字符的原文下标 + 1」——
            // 直接取 indexMap[end] 会多覆盖一个字符（那是下一个未命中的字符）
            int originalEnd = indexMap[end - 1] + 1;
            return new int[]{originalStart, originalEnd};
        }
    }

    /**
     * 归一化文本。
     *
     * @param raw 原始文本；{@code null} 或空串返回空结果
     */
    public static Normalized normalize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new Normalized("", new int[0]);
        }

        StringBuilder sb = new StringBuilder(raw.length());
        List<Integer> map = new ArrayList<>(raw.length());

        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);

            // ① 全角 → 半角
            c = toHalfWidth(c);

            // ② 去除间隔符号
            if (isSeparator(c)) {
                continue;
            }
            //    ⚠️ 数字也常被当作间隔符塞进去（「傻1逼」），但**只在它确实被当间隔用时才去**。
            //    若把所有数字都去掉，「2026年学费」会变成「年学费」，
            //    而词库里的「abc123」这类合法词条将永远匹配不上。
            if (Character.isDigit(c) && isDigitUsedAsSeparator(raw, i)) {
                continue;
            }

            // ③ 转小写
            c = Character.toLowerCase(c);

            sb.append(c);
            map.add(i);
        }

        int[] indexMap = new int[map.size()];
        for (int i = 0; i < map.size(); i++) {
            indexMap[i] = map.get(i);
        }
        return new Normalized(sb.toString(), indexMap);
    }

    /**
     * 判断原文位置 {@code i} 上的数字是否被用作"间隔符"。
     *
     * <p><b>判据</b>：紧邻的前后字符都是**非数字**（或位于首尾）时，
     * 这个数字就是被"塞进去"的间隔符，应该去掉；否则它是正常内容的一部分（如「2026」）。
     */
    private static boolean isDigitUsedAsSeparator(String raw, int i) {
        boolean prevIsDigit = i > 0 && Character.isDigit(raw.charAt(i - 1));
        boolean nextIsDigit = i + 1 < raw.length() && Character.isDigit(raw.charAt(i + 1));
        // 前后只要紧邻数字，就认为它是数字串的一部分，保留
        return !prevIsDigit && !nextIsDigit;
    }

    /**
     * 该字符是否是需要去掉的"间隔符号"。
     *
     * <p>覆盖用户最常用的绕过手法：{@code 傻*逼}、{@code 傻.逼}、{@code 傻 逼}、
     * {@code 傻-逼}、{@code 傻_逼}、{@code 傻|逼}。
     *
     * <p><b>⚠️ 刻意不去掉中文标点</b>（如 {@code ，。！}）：
     * 它们是正常语句的一部分，去掉会让"两句相邻的话"被拼成一个词，产生误伤。
     * 用户若用中文标点分隔，那更接近正常断句而不是刻意绕过。
     */
    private static boolean isSeparator(char c) {
        return switch (c) {
            case '*', '.', '-', '_', '|', '/', '\\', '~', '^', ' ', '\t', '\n', '\r', '+', '=' -> true;
            default -> false;
        };
    }

    /**
     * 全角字符 → 半角字符。
     *
     * <p>覆盖全角 ASCII（U+FF01–U+FF5E）与全角空格（U+3000）。
     * 例：{@code ＡＢＣ} → {@code abc}、{@code １２３} → {@code 123}。
     */
    private static char toHalfWidth(char c) {
        if (c == '\u3000') {
            return ' ';
        }
        if (c >= '\uFF01' && c <= '\uFF5E') {
            return (char) (c - 0xFEE0);
        }
        return c;
    }
}
