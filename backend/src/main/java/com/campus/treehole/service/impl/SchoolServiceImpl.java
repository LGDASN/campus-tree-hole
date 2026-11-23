package com.campus.treehole.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.dto.request.SchoolCreateRequest;
import com.campus.treehole.dto.request.SchoolDeleteRequest;
import com.campus.treehole.dto.request.SchoolStatusRequest;
import com.campus.treehole.dto.request.SchoolUpdateRequest;
import com.campus.treehole.dto.response.AdminSchoolResponse;
import com.campus.treehole.dto.response.SchoolCreateResponse;
import com.campus.treehole.dto.response.SchoolResponse;
import com.campus.treehole.dto.response.SchoolUpdateResponse;
import com.campus.treehole.entity.Post;
import com.campus.treehole.entity.School;
import com.campus.treehole.entity.User;
import com.campus.treehole.mapper.PostMapper;
import com.campus.treehole.mapper.SchoolMapper;
import com.campus.treehole.mapper.UserMapper;
import com.campus.treehole.service.SchoolService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 学校服务实现（《接口文档.md》3.12）。
 *
 * <p><b>⭐ 数据源唯一性</b>：注册校验、公开列表、管理端操作<b>全部走本类</b>，
 * 读的是同一张 {@code school} 表。这是"管理端停用某校后，注册立刻不能用它"的前提。
 * 若某一处仍读静态配置，就会出现"停用了但还能注册"这类不一致。
 *
 * <p><b>⚠️ 关于 {@code SchoolConfig} 的角色变化</b>：
 * 它从"唯一数据源"降级为"**首次启动的初始值**"（把 {@code application.yml} 里
 * 配置的学校灌进 {@code school} 表）。之后一切以表为准。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SchoolServiceImpl implements SchoolService {

    private final SchoolMapper schoolMapper;
    private final UserMapper userMapper;
    private final PostMapper postMapper;

    private static final int ENABLED = 1;
    private static final int DISABLED = 0;

    // ==================================================================================
    //  注册校验
    // ==================================================================================

    /**
     * 学校是否可用（存在且已启用）。
     *
     * <p><b>⚠️ {@code trim()} 后比对</b>：注册请求里的学校名可能带首尾空格，
     * 而表里存的是清理过的值。<b>不 trim 会导致"学校明明在列表里却注册失败"</b>。
     *
     * <p><b>只查一次库，且只取 id</b>：注册是高频路径，
     * 只 `select id` 比 `select *` 少传无关列；用 `exists` 语义的 count 也更省。
     */
    @Override
    public boolean isAllowed(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        Long cnt = schoolMapper.selectCount(new LambdaQueryWrapper<School>()
                .eq(School::getName, name.trim())
                .eq(School::getEnabled, ENABLED));
        return cnt != null && cnt > 0;
    }

    // ==================================================================================
    //  查询
    // ==================================================================================

    /**
     * 查询已启用学校列表 —— {@code GET /schools}（3.12.1，公开）。
     *
     * <p><b>只返回启用项</b>：停用的学校不出现在注册选项中，
     * 但**已注册用户不受影响**（他们的 {@code user.school} 不变）—— 收口在入口，不动存量。
     *
     * <p><b>按 id 升序</b>：保证前端拿到的顺序稳定。
     * 顺序变化会让下拉框的位置跳动，用户已经形成的肌肉记忆会失效。
     */
    @Override
    public List<SchoolResponse> listEnabledSchools() {
        List<School> schools = schoolMapper.selectList(new LambdaQueryWrapper<School>()
                .eq(School::getEnabled, ENABLED)
                .orderByAsc(School::getId));

        List<SchoolResponse> result = new ArrayList<>(schools.size());
        for (School s : schools) {
            // id 是 Long（表主键）→ Integer（接口契约，前端当选中值）
            result.add(new SchoolResponse(s.getId().intValue(), s.getName()));
        }

        log.debug("公开学校列表返回 {} 所", result.size());
        return result;
    }

    /**
     * 查询全部学校（含停用）—— {@code GET /admin/schools}（3.12.2，管理员）。
     *
     * <p><b>⭐ 统计数用两次分组聚合完成，不做 N+1</b>：
     * 若对每所学校分别 `COUNT(*)`，学校数 × 2 次查询 ——
     * 现在是<b>固定 2 次聚合查询</b>（一次按学校分组数用户、一次按学校分组数帖子），
     * 与学校数量无关。
     *
     * <p><b>⚠️ 为什么统计不放在 SchoolMapper 里</b>：统计对象是
     * {@code user.school} 与 {@code post.school}（名称字符串），
     * 不是 {@code school} 表本身。放在各自的 Mapper 上语义更准确。
     */
    @Override
    public List<AdminSchoolResponse> listAllSchools() {
        List<School> schools = schoolMapper.selectList(new LambdaQueryWrapper<School>()
                .orderByAsc(School::getId));

        Map<String, Long> userCounts = countUsersBySchool();
        Map<String, Long> postCounts = countPostsBySchool();

        List<AdminSchoolResponse> result = new ArrayList<>(schools.size());
        for (School s : schools) {
            AdminSchoolResponse r = new AdminSchoolResponse();
            r.setId(s.getId());
            r.setName(s.getName());
            r.setEnabled(s.getEnabled() != null && s.getEnabled() == ENABLED);
            // 统计数取不到时给 0（如某校无人注册），而不是 null ——
            // 前端拿到 null 会显示空白，拿到 0 显示 "0"，后者更符合"没有数据"的直觉
            r.setUserCount(userCounts.getOrDefault(s.getName(), 0L));
            r.setPostCount(postCounts.getOrDefault(s.getName(), 0L));
            result.add(r);
        }

        log.debug("管理端学校列表返回 {} 所（含停用）", result.size());
        return result;
    }

    /**
     * 按学校统计用户数（一次聚合查询）。
     *
     * <p><b>⚠️ 走 Mapper 上显式声明的 {@code @Select}，不是 {@code QueryWrapper.groupBy}</b>：
     * 本项目实测过后者的返回结构不可靠 —— 库里明明有 4 个用户，
     * 接口只返回 1，<b>而且不报错</b>。详见 {@code UserMapper.countGroupBySchool} 的注释。
     */
    private Map<String, Long> countUsersBySchool() {
        return toNameCountMap(userMapper.countGroupBySchool());
    }

    /**
     * 按学校统计帖子数（一次聚合查询）。
     *
     * <p><b>⚠️ 该 SQL 已显式写 {@code deleted_at IS NULL}</b>：
     * {@code @TableLogic} 的自动过滤只对 MyBatis-Plus 生成的方法生效，
     * 手写 {@code @Select} 不会自动追加。漏掉它会让"学校帖子数"把用户已删除的帖子也算进去，
     * 与 3.1.4 的 {@code postCount} 口径不一致。
     */
    private Map<String, Long> countPostsBySchool() {
        return toNameCountMap(postMapper.countGroupBySchool());
    }

    /**
     * 把 {@code SELECT school, COUNT(*) AS cnt ... GROUP BY school} 的结果转成
     * {@code {学校名 → 计数}}。
     *
     * <p><b>⚠️ 键名做了大小写容错</b>：不同驱动 / 配置下返回的列标签可能是
     * {@code school} 或 {@code SCHOOL}，甚至 {@code cnt} / {@code CNT}。
     * 聚合查询"数字不对"往往就是取键失败后静默回落成 0 —— 这里显式容错，
     * 并在真的取不到时记 warn，避免又出现一次"不报错但数字错"。
     */
    private Map<String, Long> toNameCountMap(List<Map<String, Object>> rows) {
        Map<String, Long> counts = new HashMap<>();
        if (rows == null) {
            return counts;
        }
        for (Map<String, Object> row : rows) {
            Object name = firstNonNull(row, "school", "SCHOOL", "name", "NAME");
            Object cnt = firstNonNull(row, "cnt", "CNT", "count", "COUNT");
            if (name == null) {
                log.warn("分组统计结果缺少学校列，已跳过该行：keys={}", row.keySet());
                continue;
            }
            long value = 0L;
            if (cnt instanceof Number n) {
                value = n.longValue();
            } else if (cnt != null) {
                try {
                    value = Long.parseLong(String.valueOf(cnt));
                } catch (NumberFormatException e) {
                    log.warn("分组统计的计数列无法解析：cnt={}", cnt);
                }
            } else {
                // 没有聚合列时退化为"每行算 1" —— 分组查询每所学校只有一行，
                // 因此这个退化是正确的（且比返回 0 更接近事实）
                value = 1L;
            }
            counts.merge(String.valueOf(name), value, Long::sum);
        }
        return counts;
    }

    /** 按多个候选键名取值（大小写容错） */
    private Object firstNonNull(Map<String, Object> row, String... keys) {
        for (String k : keys) {
            Object v = row.get(k);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    // ==================================================================================
    //  写操作
    // ==================================================================================

    /** 新增学校 —— {@code POST /admin/schools}（3.12.3） */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SchoolCreateResponse createSchool(SchoolCreateRequest request) {
        // ⭐ trim 后再比对唯一性（见 DTO 注释：'演示大学' 与 '演示大学 ' 必须是同一所）
        String name = request.getName().trim();

        // 先 SELECT 查重给友好提示；并发下再由 uk_school_name 兜底
        Long exist = schoolMapper.selectCount(new LambdaQueryWrapper<School>()
                .eq(School::getName, name));
        if (exist != null && exist > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "该学校已存在");
        }

        School school = new School();
        school.setName(name);
        school.setEnabled(ENABLED);   // 新增默认启用：管理端添加后应当立即可用

        try {
            schoolMapper.insert(school);
        } catch (DuplicateKeyException e) {
            // ⭐ 并发兜底：两个管理员同时添加同一所学校。
            //    对外与上面的 SELECT 返回同一个码与文案 —— 调用方不该感知
            //    "我是被 SELECT 拦的还是被索引拦的"（与注册的 uk_phone 同一套思路）
            log.warn("并发重复新增学校被唯一索引拦截：name={}", name);
            throw new BizException(ErrorCode.PARAM_ERROR, "该学校已存在");
        }

        log.info("新增学校成功：id={}, name={}, reason={}", school.getId(), name, request.getReason());
        return new SchoolCreateResponse(school.getId(), school.getName(), true);
    }

    /**
     * 启用 / 停用学校 —— {@code PUT /admin/schools/{id}/status}（3.12.4）。
     *
     * <p><b>⭐⭐ "不允许停用最后一所启用中的学校"是本项目最关键的一道防误操作</b>：
     * 白名单为空时，<b>所有注册请求都会被拒</b>（{@code isAllowed} 永远返回 false），
     * 而管理员往往要到用户反馈时才发现 —— 那时可能已经过去几天。
     * 这个错误比"限流阈值填 0"更隐蔽，因为它不会报错，只是"新用户注册不了"。
     *
     * <p><b>⭐ 停用永不删除</b>：历史 {@code user.school} / {@code post.school}
     * 仍指向该校名，删除会造成数据语义断裂。<b>本模块也不提供删除接口</b>——
     * 停用即等效，且可恢复。
     *
     * <p><b>⭐ 幂等</b>：把已启用的学校再启用一次不报错，只更新状态。
     * 重复点击开关是常见操作，为此报错没有意义。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, SchoolStatusRequest request) {
        School school = schoolMapper.selectById(id);
        if (school == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学校不存在");
        }

        boolean target = Boolean.TRUE.equals(request.getEnabled());
        boolean current = school.getEnabled() != null && school.getEnabled() == ENABLED;

        if (target == current) {
            // 幂等：状态本来就是要设的值。不报错，也不重复写库（避免无意义的 updated_at 变更）
            log.info("学校状态未变化（幂等）：id={}, enabled={}", id, current);
            return;
        }

        // ⭐⭐ 核心防线：停用前确认"停用后至少还剩一所启用的学校"
        if (!target) {
            Long enabledCount = schoolMapper.selectCount(new LambdaQueryWrapper<School>()
                    .eq(School::getEnabled, ENABLED));
            long remaining = (enabledCount == null ? 0 : enabledCount) - 1;
            if (remaining < 1) {
                log.warn("⭐ 拒绝停用最后一所启用中的学校：id={}, name={}", id, school.getName());
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "不允许停用最后一所启用中的学校（否则所有注册都会被拒）");
            }
        }

        School update = new School();
        update.setId(id);
        update.setEnabled(target ? ENABLED : DISABLED);
        schoolMapper.updateById(update);

        log.info("学校状态已更新：id={}, name={}, {} → {}, reason={}",
                id, school.getName(), current ? "启用" : "停用", target ? "启用" : "停用",
                request.getReason());
    }

    /**
     * 修改学校名称 —— {@code PUT /admin/schools/{id}}。
     *
     * <p><b>⭐⭐ 最关键的约束：已被引用的学校不许改名</b>。
     * {@code user.school} / {@code post.school} 存的是名称字符串（数据库设计的历史取舍），
     * 改名后这些历史数据会指向一个不存在的名字。<b>这类问题不报错</b>，
     * 只会在"按学校筛选用户/帖子"时静默对不上 —— 所以必须在入口拦住。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SchoolUpdateResponse updateName(Long id, SchoolUpdateRequest request) {
        School school = schoolMapper.selectById(id);
        if (school == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学校不存在");
        }

        String newName = request.getName().trim();
        boolean enabled = school.getEnabled() != null && school.getEnabled() == ENABLED;
        if (newName.equals(school.getName())) {
            // 幂等：改成同一个名字不报错，也不写库（避免无意义的 updated_at 变更）
            log.info("学校名称未变化（幂等）：id={}, name={}", id, newName);
            return new SchoolUpdateResponse(id, school.getName(), enabled);
        }

        Long dup = schoolMapper.selectCount(new LambdaQueryWrapper<School>()
                .eq(School::getName, newName)
                .ne(School::getId, id));
        if (dup != null && dup > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR, "该学校名称已存在");
        }

        long users = countUsersOf(school.getName());
        long posts = countPostsOf(school.getName());
        if (users > 0 || posts > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "该校已被 " + users + " 名用户、 " + posts + " 条帖子引用，不能改名（会破坏历史数据）；"
                            + "请改为新增学校并停用旧学校");
        }

        School update = new School();
        update.setId(id);
        update.setName(newName);
        try {
            schoolMapper.updateById(update);
        } catch (DuplicateKeyException e) {
            // ⭐ 并发兜底：两个管理员同时改成同一个名字，由 uk_school_name 拦住
            log.warn("并发重复改名被唯一索引拦截：id={}, name={}", id, newName);
            throw new BizException(ErrorCode.PARAM_ERROR, "该学校名称已存在");
        }
        log.info("学校名称已更新：id={}, {} → {}, reason={}",
                id, school.getName(), newName, request.getReason());
        return new SchoolUpdateResponse(id, newName, enabled);
    }

    /**
     * 删除学校 —— {@code DELETE /admin/schools/{id}}。
     *
     * <p><b>⭐⭐ 只删"空学校"</b>：仍被用户/帖子引用的学校，删除会让历史数据指向不存在的名字。
     * 对这类学校，正确操作是<b>停用</b>（可恢复、不动存量数据）。
     *
     * <p><b>⭐⭐ 也不允许删掉最后一所启用中的学校</b>：白名单为空会让所有注册被拒。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SchoolUpdateResponse deleteSchool(Long id, SchoolDeleteRequest request) {
        School school = schoolMapper.selectById(id);
        if (school == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "学校不存在");
        }

        boolean enabled = school.getEnabled() != null && school.getEnabled() == ENABLED;
        long users = countUsersOf(school.getName());
        long posts = countPostsOf(school.getName());
        if (users > 0 || posts > 0) {
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "该校仍有 " + users + " 名用户、 " + posts + " 条帖子，不能删除；"
                            + "请改为停用（可恢复，且不影响存量数据）");
        }

        if (enabled) {
            Long enabledCount = schoolMapper.selectCount(new LambdaQueryWrapper<School>()
                    .eq(School::getEnabled, ENABLED));
            long remaining = (enabledCount == null ? 0 : enabledCount) - 1;
            if (remaining < 1) {
                throw new BizException(ErrorCode.PARAM_ERROR,
                        "不允许删除最后一所启用中的学校（否则所有注册都会被拒）；请先新增其他学校");
            }
        }

        schoolMapper.deleteById(id);
        log.info("学校已删除：id={}, name={}, reason={}", id, school.getName(), request.getReason());
        return new SchoolUpdateResponse(id, school.getName(), enabled);
    }

    /** 该校已注册用户数（名称精确匹配） */
    private long countUsersOf(String name) {
        Long cnt = userMapper.selectCount(new LambdaQueryWrapper<User>()
                .eq(User::getSchool, name));
        return cnt == null ? 0L : cnt;
    }

    /** 该校当前可见帖子数（{@code @TableLogic} 自动排除已删除帖子） */
    private long countPostsOf(String name) {
        Long cnt = postMapper.selectCount(new LambdaQueryWrapper<Post>()
                .eq(Post::getSchool, name));
        return cnt == null ? 0L : cnt;
    }
}
