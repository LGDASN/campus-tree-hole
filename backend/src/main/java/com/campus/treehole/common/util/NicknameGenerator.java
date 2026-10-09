package com.campus.treehole.common.util;

import lombok.extern.slf4j.Slf4j;

import java.security.SecureRandom;

/**
 * 匿名昵称生成器 —— 本项目匿名机制的基础设施。
 *
 * <p><b>生成算法</b>（《数据库设计.md》anonymous_identity 表）：
 * <pre>
 *   display_name = [时间/场景前缀] + 的 + [颜色/材质修饰] + [动物/物件本体]
 *   例：今晚的橘猫、路过的银色月亮、凌晨的毛绒水母
 * </pre>
 * 三张词表 40 × 30 × 60 = <b>72,000 种组合</b>。
 *
 * <p><b>⭐ 为什么用三个数组而不是让用户自己起名</b>：{@code FR-ANON-004} 要求
 * <b>禁止昵称包含真实姓名、学号、班级、楼栋</b>。开放自定义入口意味着要维护一套
 * 敏感词过滤 + 人工审核，而"用户起的名"本身就是最强的身份线索（很多人会不自觉地
 * 用同一个网名）。<b>只从词表随机，从源头上就没有泄露身份的可能</b>，
 * 同时保留了"有趣"这个关键体验 —— 这是本项目性价比最高的设计点之一。
 *
 * <p><b>⚠️ 词表选词的三条禁令</b>（改动词表时必须遵守，这是 {@code T-ANON-004} 的验收点）：
 * <ol>
 *   <li>不含姓名、学号、班级、楼栋、院系</li>
 *   <li>不含性别倾向明显的词（避免"系统给我分配了异性昵称"这类不适）</li>
 *   <li>不含可能引发负面联想的词（本项目面向可能有情绪困扰的学生，
 *       昵称应偏温暖、中性、有趣，<b>不能出现死亡、疾病、暴力意象</b>）</li>
 * </ol>
 */
@Slf4j
public final class NicknameGenerator {

    private NicknameGenerator() {
    }

    /**
     * 用 {@link SecureRandom} 而非 {@code Random}。
     *
     * <p><b>为什么</b>：{@code java.util.Random} 的种子可被推测，连续观测若干输出即可
     * 预测后续序列。虽然昵称本身不是密钥，但<b>"可预测的昵称"削弱匿名的可信感</b>——
     * 攻击者若能预测下一个昵称，就能在昵称分配前抢注/关联。
     * {@code SecureRandom} 的代价可以忽略（本场景调用频率极低）。
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /** 词表一：时间/场景前缀（40 项） */
    private static final String[] PREFIXES = {
            // 时间
            "今晚", "昨夜", "凌晨", "清晨", "午后", "黄昏", "傍晚", "深夜", "此刻", "刚才",
            "昨天", "明天", "周末", "假期", "开学", "期末", "毕业", "多年后", "小时候", "未来",
            // 场景/状态
            "图书馆", "食堂", "操场", "宿舍", "教室", "天台", "走廊", "自习室", "校门口", "银杏道",
            "路过", "躲在", "飘在", "停在", "蹲在", "靠着", "藏在", "望向", "听见", "等待"
    };

    /** 词表二：颜色/材质修饰（30 项） */
    private static final String[] MODIFIERS = {
            "橘色", "灰色", "白色", "黑色", "蓝色", "绿色", "紫色", "粉色", "米色", "银色",
            "金色", "透明", "斑驳", "毛绒", "光滑", "皱皱", "软软", "圆圆", "扁扁", "瘦瘦",
            "胖胖", "安静", "打盹", "发光", "潮湿", "干燥", "微凉", "温热", "轻盈", "沉甸甸"
    };

    /** 词表三：动物/物件本体（60 项） */
    private static final String[] NOUNS = {
            // 动物（20）
            "橘猫", "狸花猫", "小狗", "兔子", "仓鼠", "松鼠", "刺猬", "狐狸", "小鹿", "水獭",
            "企鹅", "海豹", "水母", "鲸鱼", "章鱼", "乌龟", "鹦鹉", "麻雀", "燕子", "萤火虫",
            // 自然/天象（15）
            "月亮", "星星", "云朵", "晚霞", "朝露", "微风", "雨滴", "雪花", "落叶", "树影",
            "苔藓", "沙滩", "海浪", "彩虹", "流星",
            // 物件/食物（25）
            "台灯", "书签", "纸鹤", "风铃", "邮筒", "橡皮", "铅笔", "磁带", "邮票", "玻璃珠",
            "棉花糖", "布丁", "饭团", "栗子", "红薯", "柠檬", "青梅", "酸奶", "热可可", "关东煮",
            "烤面包", "小笼包", "糖葫芦", "爆米花", "冰棍"
    };

    /** 随机昵称后缀的字符集（小写字母 + 数字，避免大小写混淆） */
    private static final char[] SUFFIX_CHARS = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();

    /**
     * 生成一个随机昵称。
     *
     * @return 形如 {@code "今晚的橘猫"} 的昵称，长度 ≤ 5 + 1 + 3 + 3 = 12 个汉字，
     *         远小于 {@code display_name VARCHAR(32)} 的上限
     */
    public static String randomNickname() {
        String prefix = PREFIXES[RANDOM.nextInt(PREFIXES.length)];
        String modifier = MODIFIERS[RANDOM.nextInt(MODIFIERS.length)];
        String noun = NOUNS[RANDOM.nextInt(NOUNS.length)];
        return prefix + "的" + modifier + noun;
    }

    /**
     * 生成昵称冲突时的兜底后缀（形如 {@code "a7k"}）。
     *
     * <p><b>⭐ 为什么需要它</b>：{@code uk_post_name} 保证同贴内昵称不撞名，
     * 但词表只有 72,000 种组合 —— 一个热帖有几百人评论时，重名概率会显著上升。
     * 重试 5 次仍冲突是可能的，此时**必须有确定性兜底**，
     * 否则用户会遇到"发不出评论"这种无法理解、也无法自行解决的错误。
     *
     * <p>后缀加在末尾（如 {@code "今晚的橘猫a7k"}），**仍不包含任何身份信息** ——
     * 它只是把组合空间从 72,000 扩大到 72,000 × 31³ ≈ 21 亿。
     */
    public static String randomSuffix() {
        StringBuilder sb = new StringBuilder(3);
        for (int i = 0; i < 3; i++) {
            sb.append(SUFFIX_CHARS[RANDOM.nextInt(SUFFIX_CHARS.length)]);
        }
        return sb.toString();
    }

    /**
     * 生成匿名头像种子（形如 {@code "cat-7f3a1b2c"}）。
     *
     * <p><b>⭐ 为什么是"种子"而不是头像 URL</b>：前端据种子<b>本地生成几何图形</b>，
     * 服务端不存也不传任何图片。这样：
     * <ul>
     *   <li>不占用存储与带宽（几百万用户的头像成本为 0）</li>
     *   <li><b>不存在"用户上传头像泄露身份"的可能</b>——本项目根本不接受头像上传</li>
     *   <li>同一昵称两次生成的头像可能不同，但无关紧要（前端会随身份一起缓存）</li>
     * </ul>
     *
     * @param noun 昵称中的名词部分（如"橘猫"），用于让种子与昵称有微弱关联
     */
    public static String randomAvatarSeed(String noun) {
        StringBuilder sb = new StringBuilder();
        // 用名词的字符和做前缀，让"橘猫"类昵称的头像种子也偏同一族，视觉上更协调
        int hash = noun == null ? 0 : Math.abs(noun.hashCode() % 997);
        sb.append("a").append(hash).append('-');
        for (int i = 0; i < 8; i++) {
            sb.append(SUFFIX_CHARS[RANDOM.nextInt(SUFFIX_CHARS.length)]);
        }
        return sb.toString();
    }

    /** 组合空间大小（用于文档与测试断言：40 × 30 × 60 = 72,000） */
    public static int combinationSpace() {
        return PREFIXES.length * MODIFIERS.length * NOUNS.length;
    }

    /** 词表规模（供测试与文档核对） */
    public static int[] wordTableSizes() {
        return new int[]{PREFIXES.length, MODIFIERS.length, NOUNS.length};
    }

    /** 全部词表的只读快照 —— 供 {@code T-ANON-004} 的"全量扫描词表"验收使用 */
    public static String[][] allWords() {
        return new String[][]{PREFIXES.clone(), MODIFIERS.clone(), NOUNS.clone()};
    }
}
