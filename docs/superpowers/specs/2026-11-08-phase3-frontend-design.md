# 阶段三前端实施设计(Spec)

> 日期:2026-11-08 · 依据:《开发流程文档.md》阶段三前端任务表、《接口文档.md》3.1.6/3.1.7/3.1.8/3.4.x/3.5.x(2026-11-07 更新版)
> 分支:`frontend` · 状态:设计已与牢大确认(含 Mock 数据层方案)

## 1. 目标

打通核心业务闭环「发帖 → 首页看到 → 进详情 → 评论 → 点赞 → 收藏」的前端侧,
完成文档阶段三前端 10 项任务。**只动前端文件**,不碰后端代码与已有计划文档。

## 2. 范围(按文档任务表,严格不越界)

| # | 任务 | 产出 |
|---|------|------|
| 1 | api 契约修正 + Mock 基建 | 改 `api/post.js`(like/favorite 带 `{cancel}`);新建 `src/mock/` |
| 2 | 纯函数工具 | `utils/timeAgo.js`、`utils/avatar.js`、`utils/ttlOptions.js`、`composables/useCursorList.js` |
| 3 | PostCard 组件 | 重写 `components/PostCard.vue` |
| 4 | 首页信息流 | 重写 `views/home/Home.vue` + UserLayout 搜索框接入 |
| 5 | 发布页完成 | 新建 `components/TtlPicker.vue`、`components/EmotionTagPicker.vue`;改 `views/post/Publish.vue` |
| 6 | 帖子详情页 | 重写 `views/post/PostDetail.vue` |
| 7 | 评论组件 | 新建 `components/CommentList.vue` |
| 8 | 我的内容三页 | 新建 `views/user/MyPosts.vue`、`MyComments.vue`、`MyFavorites.vue` + 路由 + Profile 计数卡跳转 |
| 9 | 验证 + 文档 | vitest/build/mock 走查/真实联调尝试 + 前端修改记录 |
| 10 | 提交推送 | 分批 `feat:` commit,推 origin/frontend |

**明确不做**:编辑/删除帖子与评论的 UI(文档任务表未列,接口包装已备);`AiReplyBubble` 独立组件(阶段五任务,本阶段详情页内联渲染 AI 回复但必须带标识)。

## 3. 关键设计决策

### 3.1 契约变化(2026-11-07 更新版接口文档)

- 3.5.4/3.5.5:点赞/收藏请求体现在带 `{cancel: boolean}`(默认 false)——修正阶段二 `api/post.js` 的 `toggleLike`/`toggleFavorite` 签名,测试先行。
- 3.4.4:列表项含 `images` 数组、`avatarSeed`、`ipRegion`、`liked/favorited`、`destroyAt`;**游客必须传 `school`**(未登录且无缓存时弹学校选择,localStorage 缓存)。
- 3.5.2:评论两级内嵌,父评论只带最近 3 条回复,「展开更多」带 `parentId` 再调本接口。
- 3.1.7:我的评论带 `post` 摘要;原帖 `destroyed`/`deleted` 时置灰不可跳转。
- 3.4.5:`aiReply` 内嵌,`aiDisclosureText` **必须渲染**(法定义务);已销毁 → `20002` 友好提示;作者可见 blocked 内容 + 限制提示。

### 3.2 Mock 数据层(文档 4.3「后端未就绪时前端先写 Mock」)

- **机制**:自定义 axios `adapter`(`src/mock/adapter.js`)挂到现有 `request` 实例,拦截全部请求按契约返回 `{code, message, data}`;`src/mock/db.js` 内存数据(约 10 帖、两级评论、互动状态、我的三页数据),实现游标分页/情绪筛选/搜索/点赞收藏切换/发帖发评论等行为;同时覆盖阶段二端点(auth/schools/identity/upload/me/privacy),保证 mock 模式下全站可用。
- **零新增依赖**;上传 mock 返回 data-URI 占位图(直接可渲染)。
- **开关**:`request.js` 内 `import.meta.env.DEV && VITE_USE_MOCK !== 'false'` 时挂 adapter(TLA 动态 import,生产构建默认不含 mock);dev 默认开启(本机联调被缺库阻塞,需能立刻看到页面),真实后端就绪后设 `VITE_USE_MOCK=false` 即真联调。

### 3.3 游客学校选择

未登录进首页:无 localStorage 缓存 → 弹学校选择(`GET /schools`),选定后缓存 `treehole_guest_school`;请求带 `school` 参数。登录用户自动用账号学校。

### 3.4 分页复用

游标分页 + 上滑加载在 Home/MyPosts/MyComments/MyFavorites 四处复用 → 抽 `composables/useCursorList.js`(注入 fetcher,状态:list/loading/hasMore/cursor/loadMore/reset),可单测。

### 3.5 测试口径(沿用阶段二已确认口径)

最小 vitest:mock 分页/筛选纯函数、timeAgo/ttlLabel/avatarColor、ttlOptions、useCursorList、api 契约(toggle cancel);页面组件靠 `npm run build` + mock 模式走查 + 真实联调(库已连接,验收时尝试启动后端)。

## 4. 验收标准(文档阶段三)

- 完整走通:发布 → 首页看到 → 进详情 → 评论 → 点赞 → 收藏(mock 模式或真实后端)
- 游标分页连续翻页不重复不遗漏;情绪标签筛选生效;搜索入口可用
- TTL 选择器 5 档 + ≤24h 二次确认(BR-013);发布 `intercept` → 提示「内容正在审核」且接口成功
- 评论两级 + 展开更多 + @昵称回复 + 楼主标签;pending 评论提示
- 我的三页:状态筛选、帖子摘要、销毁置灰、收藏列表可复用 PostCard
- AI 回复必须渲染 `aiDisclosureText`;已销毁内容友好提示
- vitest 全绿、`npm run build` 通过

## 5. 边界(不做)

- 编辑/删除帖子与评论 UI;举报弹窗(阶段五);通知中心(阶段五);`AiReplyBubble` 组件(阶段五,本阶段内联);改后端任何代码与已有计划文件。
