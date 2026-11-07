# 阶段二前端实施设计(Spec)

> 日期:2026-11-07 · 依据:《开发流程文档.md》阶段二前端任务表、《接口文档.md》3.1.4 / 3.1.5 / 3.1.9 / 3.2.1 / 3.3.1 / 3.3.2 / 3.4.1 / 3.12.x
> 分支:`frontend` · 状态:设计已与牢大确认(隐私页数据源 = 前端 localStorage 镜像;测试 = 最小 vitest;验收 = 真实联调)

## 1. 目标

完成阶段二前端任务(认证 + 匿名身份 + 上传),让用户"能注册进来、能认出自己是谁、能传图",
并达成文档阶段二验收标准(D9 认证全流程联调、D12 上传 + 匿名身份联调)。
**不越过阶段二边界**:首页信息流、详情页、评论、TTL 选择器等阶段三内容一律不碰。

## 2. 范围(9 项任务,按依赖顺序)

| # | 任务 | 产出 |
|---|------|------|
| 1 | api 层 | 新建 `api/school.js`、`api/user.js`、`api/post.js`、`api/upload.js` |
| 2 | 注册页接真接口 + 学校下拉 | 改 `views/auth/Register.vue` |
| 3 | 个人中心 | 重写 `views/user/Profile.vue` |
| 4 | 隐私设置页 | 新建 `views/user/Settings.vue` + 路由 `/settings` |
| 5 | 匿名身份预览组件 | 重写 `components/AnonymousBadge.vue` |
| 6 | 图片上传组件 | 重写 `components/ImageUpload.vue` |
| 7 | 发布页骨架完善 | 改 `views/post/Publish.vue`(结构与校验就绪,提交留阶段三) |
| 8 | 管理端学校管理页 | 新建 `views/admin/SchoolManage.vue` + 路由 `/admin/schools` + 侧栏入口 |
| 9 | 联调 D9 + D12 | 启动前后端真实验证,留记录 |

已完成、本阶段不动:登录页、公约页、`stores/user.js`(已完整)、`stores/dict.js`。

## 3. 关键设计决策

### 3.1 api 层(任务 1)

- 全部复用现有 `utils/request.js` 实例(baseURL `/api/v1`、JWT 注入、`{code,message,data}` 解包、错误码 toast)。**不新建 axios 实例**(《项目结构文档.md》3.2)。
- `api/school.js`:`getSchools()`(GET /schools,公开)、`getAdminSchools()`、`createSchool({name, reason})`、`updateSchoolStatus(id, {enabled, reason})`。
- `api/user.js`:`getMe()`、`updatePrivacy(data)`、`changePassword(data)`、`getMyPosts(params)`(3.1.6,阶段三用、契约已定)。
- `api/post.js`:3.4.x 全部包装(文档任务 9 明确列出,阶段三消费)。
- `api/upload.js`:`uploadImage(file)` → POST /upload/image(multipart;文档未列此文件,属补充,记入前端修改记录)。

### 3.2 AnonymousBadge(任务 5)

- 自取数组件:mount 时 `GET /anonymous/identity`(可选 `postId` prop,发布新帖不传)。
- "换一个"调 `POST /anonymous/identity/regenerate`,带 `exclude = 当前昵称`(接口 3.3.2:避免"点了没反应")。
- `v-model` 输出身份对象(displayName 等)供发布页使用;加载态、失败态、`20001` 限流提示直读后端 message。
- **不做头像几何图形**(开发文档第八章:"匿名头像生成"为 P2 可砍)。

### 3.3 ImageUpload(任务 6)

- `el-upload` 自定义 `http-request`(走 request 实例携带 JWT)。
- 前端预校验:类型 jpeg/png/gif(拒绝 WebP 并明确告知)、单张 ≤10MB、最多 9 张;后端仍会兜底校验(20005)。
- 成功 toast「已移除照片位置信息」;`v-model` 输出 `{url, thumbUrl, ...}` 数组;支持删除已传项。
- 返回的 URL 是相对路径(`/uploads/...`),展示直接用即可(开发环境由 Vite 代理转发到后端 8080,见 3.7)。

### 3.4 Register(任务 2 + 10)

- 页面加载即请求 `GET /schools`(公开接口,注册页在拿 token 前就要渲染下拉框);`value=id / label=name`。
- 校验:手机号 11 位、密码 8-20 须含字母+数字、`agreed` 必须显式勾选(初始 false,BR-004;无短信验证码)。
- 提交成功 → `setLogin(data)` → 跳 `/home`;失败直读后端 message。

### 3.5 Profile(任务 4)

- `GET /user/me`;手机号展示后端脱敏值(**前端不做二次处理**,NFR-S-009)。
- `banUntil` 非空时展示「你将于 X 时间恢复发言」(接口 3.1.4 设计思路)。
- 三张计数卡(postCount/commentCount/favoriteCount)仅展示;跳转留阶段三(不建死链接)。

### 3.6 Settings(任务 5)

- 三个开关:likeNotify / favoriteNotify / commentNotify;**auditNotify 渲染为置灰恒开 + 说明文案**(接口 3.1.9 设计思路:置灰不可操作而非隐藏)。
- 初始值读 localStorage(默认三项全 true)——**牢大已确认此方案**(后端无 GET /user/privacy;镜像方案的换设备不一致为已接受的显示层代价)。
- 保存:`PUT /user/privacy` **显式传三项当前值**(部分更新语义下显式传全量最安全);成功后写回 localStorage。

### 3.7 Publish 骨架(任务 8)

- 正文 textarea:必填、1-2000 字(契约 3.4.1)、字数计数 + 校验提示。
- 匿名身份区(AnonymousBadge v-model)+ 图片区(ImageUpload v-model)均已可用。
- TTL 区与情绪标签区:占位文案「阶段三接入」;提交按钮禁用并标注「阶段三接入」。
- **图片展示路径**:`/uploads/**` 由后端 8080 静态映射,前端 Vite 代理需补一条 `/uploads` 代理(本阶段 ImageUpload 成功回显即依赖它)。

### 3.8 SchoolManage(任务 11)

- 表格:id / 名称 / 启用状态 / userCount / postCount(接口 3.12.2)。
- 新增弹窗:`name` + `reason` 均必填(接口 3.12.3;reason 是 operation_log 必需)。
- 启停开关:`reason` 必填 + 二次确认(ElMessageBox);「停用最后一所」的 `10001` 直读后端 message。
- 路由 `/admin/schools`(`roles: ['admin']`)+ AdminLayout 侧栏加「学校管理」。

### 3.9 测试策略(最小 vitest,已确认)

- 新增 devDependency `vitest`(不引 jsdom/@vue/test-utils;store 测试手写 localStorage mock)。
- TDD 对象:四个 api 模块(URL / 方法 / payload / Authorization 头,通过 mock `utils/request` 断言)、`stores/user.js` 回归测试(已有代码补测试)。
- 页面组件:靠 `npm run build` + 真实联调验证(项目文档口径:测试由后端负责)。

### 3.10 Git 与文档

- 全部提交落在 `frontend` 分支,按任务分批 `feat:` 提交,完成后 push origin/frontend(文档 4.1:每天结束前必须 push)。
- `前端修改记录.md` 追加记录:新增 `api/upload.js`、vitest devDependency、隐私页 localStorage 方案、Vite `/uploads` 代理;同步状态「待同步」。

## 4. 验收标准(文档阶段二)

- 能注册(agreed 必须显式 true;学校下拉真实数据)→ 自动登录 → 跳首页。
- 能登录、能拿 token 调受保护接口;退出后 token 作废(前端 10002 跳登录)。
- `/user/me` 个人中心:脱敏手机号、三类计数、受限状态提示。
- 上传真实图片成功且提示「已移除照片位置信息」;WebP 被前端拦截提示。
- 匿名身份预览显示昵称;「换一个」变化且不等于被排除昵称。
- 隐私设置三开关保存生效;审核开关置灰不可关。
- 管理端学校管理:列表/新增/启停可用,停用最后一所报错提示。
- 前端 `npm run build` 通过、vitest 全绿。

## 5. 明确不做(边界)

- 阶段三内容:首页真接口、详情页、评论、点赞收藏、TTL 选择器、情绪标签选择器、我的内容三页。
- 修改密码 UI(阶段二前端任务表未列,api 包装已备)。
- 匿名头像几何图形(P2 可砍)。
- 前端 Mock(后端接口已就绪,直接真联调)。
