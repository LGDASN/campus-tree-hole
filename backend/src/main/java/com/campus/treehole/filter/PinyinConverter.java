package com.campus.treehole.filter;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 拼音转换 —— 把中文转成**无声调拼音**，用于识别"用拼音绕过检测"的写法（《开发流程文档.md》5.3）。
 *
 * <p><b>为什么需要它</b>：{@code shazi}、{@code sha zi}、{@code SHazi} 都是常见的绕过手法。
 * 把词库侧与待检文本**都**转成拼音，这些变体就收敛到同一形式。
 *
 * <p><b>⭐⭐ 本类最重要的约束：拼音结果不参与"替换定位"</b>
 *
 * <p>拼音转换的天然难点是<b>长度会变</b>（"傻" 1 个字符 → "sha" 3 个字符），
 * 而 {@link TextNormalizer.Normalized#toOriginalRange} 依赖"归一化文本第 i 个字符
 * 对应原文第 i 个字符"。若让拼音结果参与下标计算，映射立即失效，
 * {@code replace} 处置会替换到错误的区间 —— <b>这是会直接改坏用户文字的错误</b>。
 *
 * <p><b>因此本项目采取的设计</b>：拼音转换只用于**检测**，产出一份独立的拼音文本；
 * 命中拼音文本时只影响"处置等级"（是否转待审 / 拒绝），
 * <b>不参与"替换哪个区间"的计算</b>。替换只对"原文直接命中"的结果做，
 * 这样被替换的区间一定是准确的。
 *
 * <p><b>⚠️ 词表范围（有意的收窄）</b>：只覆盖本项目词库用字 + 高频绕过用字，共
 * {@link #tableSize()} 个。不做全字库（20700 字）—— 收益极低而体积与维护成本显著上升。
 * 未收录的字符原样保留（仍可被普通匹配命中），
 * 表现为"该变体漏检"而<b>不会误报</b> —— 这是安全的失败方向。
 */
public final class PinyinConverter {

    private PinyinConverter() {
    }

    /** 常用字 → 无声调拼音 */
    private static final Map<Character, String> TABLE = buildTable();

    /**
     * 把一个中文字符转成拼音。
     *
     * @return 拼音（无声调）；非中文或未收录时返回 {@code null}
     */
    public static String toPinyin(char c) {
        return TABLE.get(c);
    }

    /**
     * 把一段文本压成**紧凑拼音串**：转拼音后去掉全部空格。
     *
     * <p><b>⭐⭐ 为什么需要"紧凑"版本（拼音变体检测的关键）</b>
     *
     * <p>{@link #toPinyinText} 用空格分隔拼音（避免 {@code xian} / {@code xi}+{@code an}
     * 这类跨字歧义）。但用户写拼音规避时<b>空格是自己随手加的</b>：
     * <pre>
     *   词条「加微信」 → jia wei xin
     *   用户写「jiaweixin」 / 「jia wei xin」 / 「jia  weixin」
     * </pre>
     * 若保留空格，上面三种写法只有第二种能命中 ——
     * <b>实际命中率会低到没有意义</b>。
     *
     * <p>紧凑化把两侧都拉平成同一形式，因此
     * <b>用户随便怎么断词都能命中</b>。
     *
     * <p><b>⚠️ 紧凑化会带回跨字歧义（{@code xian} 既可能是「先」也可能是「西安」）</b>：
     * 这是<b>有意接受的代价</b>。缓解措施在调用方 ——
     * 拼音命中的处置被<b>限制在人工复核以内</b>（见
     * {@code WordFilterContext.capPinyinAction}），因此歧义只会让内容进审核队列，
     * <b>不会直接拒发或打码</b>。
     *
     * @param text 已归一化的文本
     * @return 去掉空格的拼音串；未收录的汉字与非中文字符原样保留
     */
    public static String toCompactPinyin(String text) {
        return toPinyinText(text).replace(" ", "");
    }

    /**
     * 整段文本转拼音（**空格分隔**）。
     *
     * <p><b>⭐ 每个字的拼音之间用空格分隔</b>，原因：
     * <ul>
     *   <li>避免跨字歧义 —— {@code "xian"}（先）与 {@code "xi"+"an"}（西安）
     *       不加分隔会拼成同一个串，产生<b>误报</b></li>
     *   <li>中文单字拼音无歧义，加分隔后"词条拼音"与"文本拼音"都是唯一形式</li>
     * </ul>
     *
     * <p>非中文字符原样保留。
     *
     * @param text 已归一化的文本
     */
    public static String toPinyinText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() * 4);
        for (int i = 0; i < text.length(); i++) {
            String py = TABLE.get(text.charAt(i));
            if (py != null) {
                if (sb.length() > 0) {
                    sb.append(' ');
                }
                sb.append(py);
            } else {
                sb.append(text.charAt(i));
            }
        }
        return sb.toString();
    }

    /** 已收录的字数（供测试与文档核对） */
    public static int tableSize() {
        return TABLE.size();
    }

    /**
     * 构建字→拼音表。
     *
     * <p><b>⚠️ 维护方式</b>：手写维护，只收本项目用得到的字。
     * 若将来需要更大覆盖，应改为读取资源文件，而不是继续往这个方法里堆 ——
     * <b>但现在不值得为此引入数据文件与解析逻辑。</b>
     */
    private static Map<Character, String> buildTable() {
        Map<Character, String> m = new HashMap<>(512);

        // ---- 当前词库中出现的字（缺一个就会漏掉该词的拼音变体）----
        put(m, "傻", "sha");  put(m, "子", "zi");    put(m, "废", "fei");  put(m, "物", "wu");
        put(m, "滚", "gun");  put(m, "出", "chu");   put(m, "去", "qu");
        put(m, "加", "jia");  put(m, "微", "wei");   put(m, "信", "xin");
        put(m, "代", "dai");  put(m, "写", "xie");   put(m, "刷", "shua"); put(m, "单", "dan");
        put(m, "约", "yue");  put(m, "炮", "pao");
        put(m, "自", "zi");   put(m, "杀", "sha");   put(m, "残", "can");
        put(m, "不", "bu");   put(m, "想", "xiang"); put(m, "活", "huo");
        put(m, "身", "shen"); put(m, "份", "fen");   put(m, "证", "zheng");
        put(m, "号", "hao");
        put(m, "测", "ce");   put(m, "试", "shi");   put(m, "变", "bian"); put(m, "体", "ti");

        // ---- 谐音替代常用字（拼音变体检测用，FR-WORD-002）----
        // ⭐ 为什么这几类字必须收：**谐音规避**（同音不同字）要靠它们把
        //    「加维信」也转成 jiaweixin，才能与词条「加微信」的拼音对上。
        //    若缺一个字，该词的谐音变体就会静默漏检（字面检测仍正常）。
        // ⚠️ 这条路径的覆盖度**完全取决于字表**：词条与谐音写法里的每个字都必须在表内。
        //    因此谐音检测的召回率低于字母型（字母型只要词条的字在表内即可）。
        put(m, "沙", "sha");  put(m, "砂", "sha");   put(m, "纱", "sha");  put(m, "刹", "sha");
        put(m, "带", "dai");  put(m, "袋", "dai");   put(m, "维", "wei");  put(m, "威", "wei");

        // ---- 高频绕过/组合用字 ----
        put(m, "逼", "bi");   put(m, "蠢", "chun");  put(m, "笨", "ben");  put(m, "猪", "zhu");
        put(m, "狗", "gou");  put(m, "死", "si");    put(m, "妈", "ma");   put(m, "爸", "ba");
        put(m, "你", "ni");   put(m, "我", "wo");    put(m, "他", "ta");   put(m, "她", "ta");
        put(m, "的", "de");   put(m, "了", "le");    put(m, "是", "shi");  put(m, "在", "zai");
        put(m, "有", "you");  put(m, "人", "ren");   put(m, "大", "da");   put(m, "小", "xiao");
        put(m, "好", "hao");  put(m, "坏", "huai");  put(m, "真", "zhen"); put(m, "假", "jia");
        put(m, "一", "yi");   put(m, "二", "er");    put(m, "三", "san");  put(m, "四", "si");
        put(m, "五", "wu");   put(m, "六", "liu");   put(m, "七", "qi");   put(m, "八", "ba");
        put(m, "九", "jiu");  put(m, "十", "shi");
        put(m, "钱", "qian"); put(m, "买", "mai");   put(m, "卖", "mai");  put(m, "赚", "zhuan");
        put(m, "群", "qun");  put(m, "码", "ma");    put(m, "扫", "sao");
        put(m, "链", "lian"); put(m, "接", "jie");   put(m, "网", "wang"); put(m, "站", "zhan");
        put(m, "学", "xue");  put(m, "生", "sheng"); put(m, "老", "lao");  put(m, "师", "shi");
        put(m, "校", "xiao"); put(m, "课", "ke");    put(m, "考", "kao");  put(m, "分", "fen");
        put(m, "作", "zuo");  put(m, "业", "ye");    put(m, "抄", "chao"); put(m, "答", "da");
        put(m, "案", "an");   put(m, "题", "ti");    put(m, "论", "lun");  put(m, "文", "wen");
        put(m, "药", "yao");  put(m, "医", "yi");    put(m, "院", "yuan"); put(m, "病", "bing");
        put(m, "痛", "tong"); put(m, "苦", "ku");    put(m, "累", "lei");  put(m, "难", "nan");
        put(m, "过", "guo");  put(m, "受", "shou");  put(m, "帮", "bang"); put(m, "救", "jiu");
        put(m, "跳", "tiao"); put(m, "楼", "lou");   put(m, "割", "ge");   put(m, "腕", "wan");
        put(m, "安", "an");   put(m, "眠", "mian");  put(m, "睡", "shui"); put(m, "觉", "jiao");
        put(m, "哭", "ku");   put(m, "笑", "xiao");  put(m, "气", "qi");   put(m, "怒", "nu");
        put(m, "恨", "hen");  put(m, "爱", "ai");    put(m, "喜", "xi");   put(m, "欢", "huan");
        put(m, "朋", "peng"); put(m, "友", "you");   put(m, "同", "tong"); put(m, "伴", "ban");
        put(m, "谁", "shui"); put(m, "什", "shen");  put(m, "么", "me");   put(m, "哪", "na");
        put(m, "里", "li");   put(m, "天", "tian");  put(m, "地", "di");   put(m, "年", "nian");
        put(m, "月", "yue");  put(m, "日", "ri");    put(m, "时", "shi");  put(m, "间", "jian");
        put(m, "点", "dian"); put(m, "现", "xian");  put(m, "后", "hou");  put(m, "前", "qian");
        put(m, "来", "lai");  put(m, "回", "hui");   put(m, "到", "dao");  put(m, "从", "cong");
        put(m, "对", "dui");  put(m, "错", "cuo");   put(m, "能", "neng"); put(m, "会", "hui");
        put(m, "要", "yao");  put(m, "还", "hai");   put(m, "就", "jiu");  put(m, "都", "dou");
        put(m, "很", "hen");  put(m, "太", "tai");   put(m, "最", "zui");  put(m, "更", "geng");
        put(m, "没", "mei");  put(m, "别", "bie");   put(m, "再", "zai");  put(m, "又", "you");
        put(m, "也", "ye");   put(m, "才", "cai");   put(m, "只", "zhi");  put(m, "但", "dan");
        put(m, "而", "er");   put(m, "或", "huo");   put(m, "因", "yin");  put(m, "为", "wei");
        put(m, "所", "suo");  put(m, "以", "yi");    put(m, "如", "ru");   put(m, "果", "guo");
        put(m, "虽", "sui");  put(m, "然", "ran");   put(m, "可", "ke");   put(m, "这", "zhe");
        put(m, "那", "na");   put(m, "些", "xie");   put(m, "个", "ge");   put(m, "们", "men");

        return Collections.unmodifiableMap(m);
    }

    private static void put(Map<Character, String> m, String ch, String py) {
        m.put(ch.charAt(0), py);
    }
}
