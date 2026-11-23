package com.campus.treehole.controller;

import com.campus.treehole.common.exception.BizException;
import com.campus.treehole.common.exception.ErrorCode;
import com.campus.treehole.common.redis.CacheKeys;
import com.campus.treehole.common.redis.CacheUtil;
import com.campus.treehole.common.result.Result;
import com.campus.treehole.common.util.NicknameGenerator;
import com.campus.treehole.dto.request.RegenerateIdentityRequest;
import com.campus.treehole.dto.response.AnonymousIdentityResponse;
import com.campus.treehole.enums.IdentityScope;
import com.campus.treehole.security.UserContext;
import com.campus.treehole.security.annotation.RequireLogin;
import com.campus.treehole.service.AuthService;
import com.campus.treehole.service.IdentityView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * 匿名身份预览接口（《接口文档.md》3.3）。
 *
 * <p><b>⭐ 本 Controller 只做三件事</b>：取上下文 userId、调
 * {@code AuthService.getOrCreateIdentity}、把结果转成响应 DTO。
 * <b>昵称生成与三条硬规则全部在 Service 一处</b>（《项目结构文档.md》第四章第 4 条硬约束）。
 *
 * <p><b>⚠️ 响应里绝不能有 {@code userId}</b>：
 * {@link IdentityView} 已从类型上保证拿不到它，本类再做一次显式逐字段转换，
 * 让"响应里有哪些字段"在代码里看得见。
 */
@Slf4j
@Tag(name = "03. 匿名身份", description = "发布前预览匿名昵称 / 换一个")
@RestController
@RequestMapping("/anonymous")
@RequireLogin
@RequiredArgsConstructor
public class AnonymousController {

    private final AuthService authService;
    private final CacheUtil cacheUtil;
    private final com.campus.treehole.config.SystemParams systemParams;

    /**
     * 获取匿名身份 —— {@code GET /anonymous/identity}（3.3.1）。
     *
     * <p><b>⭐ 为什么要在发布前展示身份</b>：匿名产品的最大心理门槛是
     * "我不知道自己会以什么面貌出现"。把它前置到发布前，用户能看见"今晚的橘猫"这个具体形象，
     * <b>陌生感立刻变成可感知的趣味</b>（FR-ANON-003，本项目产品亮点 BR-021 的配套设计）。
     *
     * <p><b>⚠️ 不传 {@code postId} 时返回候选身份（{@code anonymousIdentityId} 为 null）</b>，
     * 不落库 —— 否则用户反复预览会产生大量垃圾身份记录。
     */
    @Operation(summary = "获取匿名身份（发布前预览）",
            description = """
                    返回当前用户在当前上下文将使用的匿名昵称与头像种子，
                    让用户在点击发布前就看到"我将显示为：今晚的橘猫"（FR-ANON-003）。

                    **参数**：
                    - `postId` 有值 → 编辑已有帖子 / 在帖子下评论 → **贴内稳定**（同一帖子复用同一昵称）
                    - `postId` 不传 → 发布新帖前预览 → 返回**候选身份**（`anonymousIdentityId` 为 null，**不落库**）

                    **⚠️ 候选身份不落库**：用户反复预览不会产生垃圾记录；真正写入发生在发帖时。
                    前端若拿到 `anonymousIdentityId = null`，发帖时不必回传该字段。

                    **头像**：`avatarSeed` 是前端**本地生成几何图形**的种子，服务端不存也不传任何图片 ——
                    本项目不接受头像上传，从源头上排除"头像泄露身份"。
                    """)
    @GetMapping("/identity")
    public Result<AnonymousIdentityResponse> identity(
            @RequestParam(required = false) Long postId,
            @RequestParam(required = false) String scope) {
        Long userId = UserContext.requireUserId();
        IdentityScope identityScope = parseScope(scope);

        // ⚠️ 日抛（daily）身份本期不落库：
        //    接口文档 3.3.1 明确"预生成的候选身份先不落库，等真正发布时才写入"。
        //    日抛身份没有 postId 可绑定，无法用 (post_id, user_id) 做稳定查询，
        //    因此与"新帖预览"走同一条候选路径（阶段三发帖时再落库）。
        if (identityScope == IdentityScope.DAILY) {
            String name = NicknameGenerator.randomNickname();
            IdentityView candidate = IdentityView.candidate(name,
                    NicknameGenerator.randomAvatarSeed(name), IdentityScope.DAILY.getCode());
            return Result.success(toResponse(candidate, IdentityScope.DAILY));
        }

        // postId 为 null（发布新帖）时 Service 内部同样返回候选身份
        IdentityView view = authService.getOrCreateIdentity(postId, userId);
        return Result.success(toResponse(view, identityScope));
    }

    /**
     * 换一个匿名昵称 —— {@code POST /anonymous/identity/regenerate}（3.3.2）。
     *
     * <p><b>⭐ 为什么限流 20 次/分钟</b>：若无限换，用户可反复刷新<b>枚举出词表全集</b>，
     * 进而推断"哪些昵称是系统可能给我的"。虽然这本身不泄露身份，
     * 但会削弱"昵称随机"的可信感。20 次/分钟对正常用户完全够用。
     *
     * <p><b>本接口不落库</b>：与 3.3.1 同理，真正写入发生在发帖时（阶段三）。
     */
    @Operation(summary = "换一个匿名昵称",
            description = """
                    重新随机生成一个候选匿名昵称（用户对当前昵称不满意时调用）。

                    **`exclude`**：传当前显示的昵称，服务端生成时排除它 ——
                    避免"点了换一个结果没变"的糟糕体验。
                    （候选身份未落库，服务端不知道用户当前看到的是哪个，所以由前端带上。）

                    **限流 20 次/分钟**（`20001`）：防止反复刷新枚举出词表全集，
                    那会削弱"昵称随机"的可信感。

                    **本接口不落库**：与 3.3.1 同理，真正写入发生在发帖时。
                    """)
    @PostMapping("/identity/regenerate")
    public Result<AnonymousIdentityResponse> regenerate(
            @Valid @RequestBody(required = false) RegenerateIdentityRequest request) {

        Long userId = UserContext.requireUserId();
        String exclude = request == null ? null : request.getExclude();
        IdentityScope identityScope = parseScope(request == null ? null : request.getScope());

        // ---- 限流：按 userId 维度（不是 IP —— 同一校园网出口 IP 会误伤整栋宿舍楼）----
        String key = CacheKeys.rateRegenerate(userId);
        long used = cacheUtil.increment(key, Duration.ofMinutes(1));
        if (used == -1) {
            // Redis 不可用：降级放行（《开发流程文档.md》降级铁律）。
            // 换昵称不涉及安全边界，宁可暂时不限制，也不要让功能不可用。
            log.warn("[降级] 换昵称限流不可用（Redis 异常），本次放行");
        } else if (used > systemParams.getRegenerateLimit().getPerHour()) {
            // ⚠️ 阈值读的是 Limit.perHour，但计数窗口是"每分钟" —— 这不是取错字段：
            //    管理端把该参数标注为"换昵称限流(每分钟)"，AdminServiceImpl.applyLimit
            //    会把入参 perMinute 写进内部 perHour 字段（与 search 限流同一套取舍，
            //    见 SystemParams.Limit 的字段说明）。默认 20，即 20 次/分钟（文档 3.3.2）。
            log.warn("换昵称超限：userId={}, 本分钟第 {} 次", userId, used);
            throw new BizException(ErrorCode.RATE_LIMITED, "换昵称太频繁了，请稍后再试");
        }

        // ⭐ 生成候选时排除用户当前看到的那一个。
        //    72,000 种组合里随机撞上同一个的概率极低，但"排除"是零成本的确定性保证 ——
        //    对用户来说"点了没反应"是非常糟糕的体验，不值得赌概率。
        String name = NicknameGenerator.randomNickname();
        int guard = 0;
        while (exclude != null && !exclude.isBlank() && exclude.equals(name) && guard++ < 5) {
            name = NicknameGenerator.randomNickname();
        }

        IdentityView view = IdentityView.candidate(name,
                NicknameGenerator.randomAvatarSeed(name), identityScope.getCode());
        return Result.success(toResponse(view, identityScope));
    }

    // ==================================================================================
    //  辅助
    // ==================================================================================

    /**
     * 解析 scope 参数。
     *
     * <p><b>非法值按默认处理而不是报错</b>：scope 是可选参数，
     * 传了个不认识的值多半是前后端版本差异，回落到默认的 {@code post} 比直接失败更合理。
     */
    private IdentityScope parseScope(String scope) {
        if (scope == null || scope.isBlank()) {
            return IdentityScope.POST;
        }
        IdentityScope parsed = IdentityScope.fromCode(scope.trim());
        return parsed == null ? IdentityScope.POST : parsed;
    }

    /**
     * 转成响应 DTO。
     *
     * <p><b>⭐ 显式逐字段赋值，不用 {@code BeanUtils.copyProperties}</b>：
     * 一旦 {@link IdentityView} 将来加了敏感字段，反射拷贝会<b>静默地</b>把它带进响应；
     * 而逐字段赋值时"多出来的字段"不会自动出现（DTO 没有对应属性）。
     * 多写几行的代价，换"响应字段可控"这个性质，是划算的。
     */
    private AnonymousIdentityResponse toResponse(IdentityView view, IdentityScope scope) {
        AnonymousIdentityResponse resp = new AnonymousIdentityResponse();
        resp.setAnonymousIdentityId(view.getId());
        resp.setDisplayName(view.getDisplayName());
        resp.setAvatarSeed(view.getAvatarSeed());
        // 以 view 上的实际 scope 为准（可能来自已落库的身份），为空时回落到入参
        resp.setScope(view.getScope() == null ? scope.getCode() : view.getScope());
        resp.setExpireAt(view.getExpireAt());
        return resp;
    }
}
