package com.campus.treehole.filter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * AC 自动机（Aho–Corasick）—— Trie 树 + 失败指针，一次扫描命中所有模式串。
 *
 * <p><b>⭐⭐ 本项目算法含量最高的部分</b>（《开发流程文档.md》5.3）。
 *
 * <p><b>为什么需要它</b>：朴素遍历是"对每个词条扫一遍全文"，
 * 复杂度 {@code O(词库规模 × 文本长度)} —— 词库涨到一万条时，2000 字的帖子要比较两千万次。
 * AC 自动机把复杂度降到 {@code O(文本长度 + 命中数)}，<b>与词库规模无关</b>。
 *
 * <p><b>核心思想</b>：把"每个词条各自匹配"变成"文本只走一遍"。
 * 文本指针<b>永不回退</b>：失配时沿失败指针跳到"最长真后缀对应的节点"继续，
 * 而不是回到开头重来。
 *
 * <p><b>⚠️ 失败指针写错不会抛异常，只会静默漏匹配</b> ——
 * 这是最危险的一类 bug（测试全绿、上线漏检）。因此
 * {@code AcAutomatonTest} 必须覆盖失败指针的正确性，<b>这块代码不许"凭感觉写"</b>。
 *
 * <p><b>本类不可变（immutable）</b>：构造完成后所有字段只读，
 * 因此可安全地被多个匹配线程并发读取。热更新时构建**新的**实例再原子替换引用，
 * <b>绝不原地修改</b>正在被读取的自动机（见 {@link WordFilterContext}）。
 */
public final class AcAutomaton {

    /**
     * Trie 节点。
     *
     * <p>子节点用 {@link HashMap} 而不是数组：模式串字符集是中文（几万种可能），
     * 数组会浪费大量空间；而每个节点的子节点数很少（词条共享前缀），哈希表更合适。
     */
    private static final class Node {
        /** 子节点：字符 → 节点 */
        final Map<Character, Node> children = new HashMap<>(4);

        /**
         * 失败指针：在本节点失配时跳到哪个节点继续匹配。
         *
         * <p>语义是"本节点所代表字符串的**最长真后缀**，且该后缀是某个模式串的前缀"。
         * 根节点的失败指针指向自己（便于统一处理，避免 null 判断）。
         */
        Node fail;

        /**
         * 在本节点结束的词条。
         *
         * <p><b>⚠️ 用列表而不是单个值</b>：一个节点可能同时是多个模式串的终点
         * （如同时存在"废物"与"你这个废物"，或"废物"与"物"）。
         * 只存一个会漏掉另一个 —— 而"漏掉的那个"可能正是更严重的动作。
         * 另外 BFS 阶段会把失败节点的词条**合并**进来，因此这里也承载"后缀词条"。
         */
        final List<WordEntry> outputs = new ArrayList<>(1);

        /** 该节点深度（根为 0）—— 用于调试与测试断言 */
        final int depth;

        Node(int depth) {
            this.depth = depth;
        }
    }

    /**
     * 一个模式串（词条）。
     *
     * @param word     词条原文（已归一化，见 {@link TextNormalizer}）
     * @param category 分类
     * @param action   命中动作
     */
    public record WordEntry(String word, String category, String action) {
    }

    private final Node root = new Node(0);

    /** 词条数量（用于测试与日志） */
    private final int size;

    /**
     * 构建自动机。
     *
     * <p><b>⭐ 构建分两步，顺序不可颠倒</b>：
     * <ol>
     *   <li><b>建 Trie</b>：把所有模式串逐字符插入</li>
     *   <li><b>BFS 建失败指针</b>：必须<b>逐层广度优先</b> ——
     *       一个节点的失败指针依赖"它父节点的失败指针"，
     *       BFS 保证父节点总是先于子节点被处理。
     *       <b>用 DFS 建失败指针是错的</b>（会用到尚未计算的值）。</li>
     * </ol>
     *
     * @param words 词条（调用方已按 {@code match_type} 过滤，只含 {@code exact} / {@code contains}）
     */
    public AcAutomaton(List<WordEntry> words) {
        List<WordEntry> valid = new ArrayList<>();
        if (words != null) {
            for (WordEntry w : words) {
                if (w != null && w.word() != null && !w.word().isEmpty()) {
                    valid.add(w);
                }
            }
        }
        this.size = valid.size();

        // ---- 第一步：构建 Trie 树 ----
        for (WordEntry entry : valid) {
            Node cur = root;
            for (int i = 0; i < entry.word().length(); i++) {
                char c = entry.word().charAt(i);
                Node parent = cur;
                cur = cur.children.computeIfAbsent(c, k -> new Node(parent.depth + 1));
            }
            cur.outputs.add(entry);
        }

        // ---- 第二步：BFS 构建失败指针 ----
        buildFailureLinks();
    }

    /**
     * 广度优先构建失败指针。
     *
     * <p><b>算法</b>（伪码）：
     * <pre>
     *   根的直接子节点：fail 指向根，入队
     *   while 队列非空：
     *     取出节点 u
     *     for u 的每个子节点 (字符 c, 节点 v):
     *         Node f = u.fail
     *         while (f != root &amp;&amp; !f.children.containsKey(c)) f = f.fail
     *         Node candidate = f.children.get(c)
     *         v.fail = (candidate != null &amp;&amp; candidate != v) ? candidate : root
     *         if (v.fail != root) v.outputs.addAll(v.fail.outputs)   // ⭐ 见下
     *         入队 v
     * </pre>
     *
     * <p><b>⭐⭐ 两个最容易写错的点（写错不报错，只静默漏匹配）</b>：
     * <ol>
     *   <li><b>必须合并 {@code v.fail} 的 outputs</b>：
     *       当模式串"她"是另一个模式串"她妈"的后缀时，
     *       走到"她妈"的终点节点若只看自己的 outputs，就会漏掉"她"这个命中。
     *       <b>合并后，"后缀本身也是模式串"的情况才能被检出。</b></li>
     *   <li><b>根的子节点的 fail 必须是根，而不是它自己</b>：
     *       否则第一层节点失配时会原地打转。这里用 {@code candidate != v} 的兜底保证 ——
     *       因为 {@code u.fail} 为根时，{@code root.children.get(c)} 可能正好是 v 自己。</li>
     * </ol>
     */
    private void buildFailureLinks() {
        Deque<Node> queue = new ArrayDeque<>();

        // 根的直接子节点：失败指针指向根
        for (Node child : root.children.values()) {
            child.fail = root;
            queue.addLast(child);
        }

        while (!queue.isEmpty()) {
            Node u = queue.pollFirst();

            for (Map.Entry<Character, Node> e : u.children.entrySet()) {
                char c = e.getKey();
                Node v = e.getValue();

                // 从 u 的失败指针出发，找一个含有字符 c 子节点的祖先
                Node f = u.fail;
                while (f != root && !f.children.containsKey(c)) {
                    f = f.fail;
                }
                Node candidate = f.children.get(c);
                // ⚠️ candidate == v 意味着找到的是自己（u.fail 为根且根的这个子节点就是 v），
                //    此时必须回落到根，否则失败指针自指会让匹配死循环
                v.fail = (candidate != null && candidate != v) ? candidate : root;

                // ⭐ 关键：把失败节点的 outputs 合并进来，
                //    保证"某个词条是另一个词条后缀"时也能被检出
                if (v.fail != root && !v.fail.outputs.isEmpty()) {
                    v.outputs.addAll(v.fail.outputs);
                }

                queue.addLast(v);
            }
        }
    }

    /**
     * 在**已归一化**的文本上扫描，返回所有命中。
     *
     * <p><b>⭐ 为什么不在这里做归一化</b>：归一化后的下标要能映射回原文
     * （{@code replace} 处置需要），而映射关系由 {@link TextNormalizer} 持有。
     * 本类只负责"在给定文本上找位置"，职责单一。
     *
     * <p><b>复杂度</b>：{@code O(n + m)}，n 为文本长度、m 为命中数，
     * <b>与词库规模无关</b> —— 这正是选 AC 自动机的理由。
     *
     * @param text 已归一化的文本；{@code null} 或空串返回空列表
     */
    public List<MatchResult> match(String text) {
        List<MatchResult> results = new ArrayList<>();
        if (text == null || text.isEmpty() || size == 0) {
            return results;
        }

        Node cur = root;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);

            // 失配时沿失败指针回退。注意：回退的是**自动机状态**，文本指针 i 不回退
            while (cur != root && !cur.children.containsKey(c)) {
                cur = cur.fail;
            }
            Node next = cur.children.get(c);
            cur = (next != null) ? next : root;

            // 当前状态的所有 outputs 都以 i 结尾
            for (WordEntry entry : cur.outputs) {
                int end = i + 1;
                int start = end - entry.word().length();
                results.add(new MatchResult(entry.word(), start, end,
                        "contains", entry.category(), entry.action()));
            }
        }
        return results;
    }

    /**
     * 整段文本**恰好等于**某个 {@code exact} 词条时，返回该命中的完整结果。
     *
     * <p>与 {@link #match} 的区别：只有完全相等才算命中。
     * 实现上直接走一遍 Trie，<b>失配立即返回</b> ——
     * 精确匹配不需要失败指针回退。
     *
     * <p><b>⭐⭐ 为什么返回 {@link MatchResult} 而不是 {@code boolean}（本方法的存在理由）</b>
     *
     * <p>调用方（{@code WordFilterServiceImpl}）命中后<b>需要知道动作与分类</b>：
     * 没有动作就无从判断"该拒还是该记录"，没有分类就无法做运营统计。
     *
     * <p>此前的实现是<b>两次独立遍历</b>：
     * <ol>
     *   <li>{@code matchExact()} 走一遍 Trie，只拿 {@code boolean}</li>
     *   <li>{@code exactActionOf()} 再走一遍 {@code match()} 并过滤
     *       {@code start == 0 && end == 长度}，反查动作</li>
     * </ol>
     * 这两遍**逻辑上等价、但由两份代码实现**。
     * 一旦某天有人改了其中一边（比如给 {@code match} 加个边界条件），
     * 就会出现「<b>第 1 步说命中了、第 2 步查不到动作</b>」——
     * 结果是拿不到动作、命中被当成"无意见"，
     * <b>本该处置的内容会被判为完全干净</b>。这类不一致极难发现。
     *
     * <p><b>现在只有一份实现</b>：{@link #matchExact} 成了本方法的薄包装，
     * <b>结构上不可能分叉</b>。
     *
     * <p><b>⭐ 同时修正了 category 丢失</b>：旧实现在构造命中时把
     * {@code category} 硬编码为 {@code null}，而词条上其实有分类 ——
     * 那是"为了拿动作而重写了一遍命中对象"的副作用。现在直接复用词条自带的值。
     *
     * @param text 已归一化的文本
     * @return 命中结果（{@code start = 0}、{@code end = 文本长度}）；未精确命中返回 {@code null}
     */
    public MatchResult matchExactResult(String text) {
        if (text == null || text.isEmpty() || size == 0) {
            return null;
        }
        Node cur = root;
        for (int i = 0; i < text.length(); i++) {
            Node next = cur.children.get(text.charAt(i));
            if (next == null) {
                return null;   // 失配立即返回
            }
            cur = next;
        }
        if (cur.outputs.isEmpty()) {
            return null;
        }

        // ⭐ 理论上同一段文本可以被多条同形词条命中（不同动作/分类）。
        //    此时按"动作最严重"的那条返回 —— 与 Service 侧"取最严重动作"的口径一致。
        //    取最严重的比较逻辑用本包内的 MatchResult 动作比较，
        //    不在自动机里另写一份严重度表（那会与 WordFilterContext 的定义分叉）。
        MatchResult best = null;
        int bestSeverity = -1;
        for (WordEntry entry : cur.outputs) {
            MatchResult candidate = new MatchResult(entry.word(), 0, text.length(),
                    "exact", entry.category(), entry.action());
            int s = WordFilterContext.severityOf(entry.action());
            if (s > bestSeverity) {
                bestSeverity = s;
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 整段文本是否**恰好等于**某个 {@code exact} 词条。
     *
     * <p><b>⭐ 本方法只是 {@link #matchExactResult} 的薄包装</b> ——
     * 判断逻辑只有一份实现，不存在"两处判定不一致"的可能。
     * 保留它是因为"只关心是否命中"的调用方（如测试与将来的前置校验）
     * 不该被迫解构一个 {@link MatchResult}。
     */
    public boolean matchExact(String text) {
        return matchExactResult(text) != null;
    }

    /** 词条数量 */
    public int size() {
        return size;
    }

    /**
     * 节点总数（含根）—— 仅用于测试与调试。
     *
     * <p>可据此判断 Trie 是否按预期共享了前缀：
     * 插入 n 个互不共享前缀、长度为 L 的词条，节点数应为 {@code 1 + n × L}。
     */
    public int nodeCount() {
        int count = 1;
        Deque<Node> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            Node n = stack.pop();
            for (Node c : n.children.values()) {
                count++;
                stack.push(c);
            }
        }
        return count;
    }

    /**
     * 查询某个词条的终端节点的失败指针指向哪个字符串（**仅用于测试**）。
     *
     * <p><b>为什么需要它</b>：失败指针写错只会静默漏匹配，
     * 因此测试必须能<b>直接断言"失败指针指向了正确的最长真后缀"</b>，
     * 而不是只看最终有没有命中 —— 后者在多数用例里仍然会通过。
     *
     * @param word 已插入的词条
     * @return 失败指针对应节点的字符串；{@code root} 返回空串；词条不存在返回 {@code null}
     */
    public String failTargetOf(String word) {
        Node cur = root;
        for (int i = 0; i < word.length(); i++) {
            cur = cur.children.get(word.charAt(i));
            if (cur == null) {
                return null;
            }
        }
        if (cur.fail == null || cur.fail == root) {
            return "";
        }
        List<Character> path = new ArrayList<>();
        return findPath(root, cur.fail, path) ? join(path) : null;
    }

    /** DFS 找从 root 到 target 的路径（不含 root 本身） */
    private boolean findPath(Node cur, Node target, List<Character> path) {
        if (cur == target) {
            return true;
        }
        for (Map.Entry<Character, Node> e : cur.children.entrySet()) {
            path.add(e.getKey());
            if (findPath(e.getValue(), target, path)) {
                return true;
            }
            path.remove(path.size() - 1);
        }
        return false;
    }

    private String join(List<Character> path) {
        StringBuilder sb = new StringBuilder(path.size());
        for (char c : path) {
            sb.append(c);
        }
        return sb.toString();
    }
}
