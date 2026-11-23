<template>
  <div class="admin-layout">
    <aside class="admin-aside">
      <div class="admin-logo">树洞管理端</div>
      <!-- ⭐ 菜单按"治理链路"分组：内容 → 规则 → 账号 → 系统 → 审计。
           内容处置不再占一个菜单位，改为顶栏按钮 / 带参跳转打开的弹窗（见下方 Dialog）。 -->
      <el-menu :default-active="route.path" router class="admin-menu">
        <el-menu-item-group title="内容治理">
          <el-menu-item index="/admin/audit">审核队列</el-menu-item>
          <el-menu-item index="/admin/ai-labels">AI 识别结果</el-menu-item>
        </el-menu-item-group>
        <template v-if="userStore.role === 'admin'">
          <el-menu-item-group title="规则维护">
            <el-menu-item index="/admin/words">敏感词管理</el-menu-item>
            <el-menu-item index="/admin/topics">话题管理</el-menu-item>
          </el-menu-item-group>
          <el-menu-item-group title="账号与组织">
            <el-menu-item index="/admin/users">用户管理</el-menu-item>
            <el-menu-item index="/admin/schools">学校管理</el-menu-item>
          </el-menu-item-group>
          <el-menu-item-group title="系统设置">
            <el-menu-item index="/admin/ai">AI 配置</el-menu-item>
            <el-menu-item index="/admin/params">参数配置</el-menu-item>
          </el-menu-item-group>
          <el-menu-item-group title="审计记录">
            <el-menu-item index="/admin/logs">操作日志</el-menu-item>
          </el-menu-item-group>
        </template>
      </el-menu>
    </aside>
    <div class="admin-main">
      <header class="admin-top">
        <span class="admin-title">{{ route.meta.title }}</span>
        <div class="admin-actions">
          <!-- ⭐ 内容处置：窗口形式。任何管理页都能从这里打开；也可用 /admin/audit?dispose=123 跳转直达 -->
          <el-button class="quick-dispose" @click="openDispose">
            <el-icon><EditPen /></el-icon>
            <span>内容处置</span>
          </el-button>
          <ThemeSwitcher />
          <router-link to="/home" class="back-link tap-target">返回用户端</router-link>
          <el-button text @click="handleLogout">退出登录</el-button>
        </div>
      </header>
      <main class="admin-content">
        <router-view />
      </main>
    </div>

    <ContentDispositionDialog v-model="disposeVisible" :post-id="disposePostId" />
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { logout as logoutApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import ThemeSwitcher from '@/components/ThemeSwitcher.vue'
import ContentDispositionDialog from '@/components/ContentDispositionDialog.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const notificationStore = useNotificationStore()

// —— 内容处置窗口 ——
// ⭐ 它是"窗口"而不是菜单页：顶栏按钮可直接打开；其它页面通过
//    /admin/<当前页>?dispose=<帖子ID> 跳转进来时自动打开并预填 ID。
const disposeVisible = ref(false)
const disposePostId = ref('')

function openDispose() {
  disposePostId.value = ''
  disposeVisible.value = true
}

/** 消费 ?dispose= 参数：数字则预填 ID，其它值（如 new）只打开空窗口 */
function consumeDisposeQuery() {
  const raw = route.query.dispose
  if (raw == null) return
  const value = Array.isArray(raw) ? String(raw[0]) : String(raw)
  disposePostId.value = /^\d+$/.test(value) ? value : ''
  disposeVisible.value = true
  // 打开后立即从地址栏移除参数：刷新不会反复弹窗，也不会污染复制出去的链接
  const query = { ...route.query }
  delete query.dispose
  router.replace({ path: route.path, query })
}

watch(() => route.query.dispose, consumeDisposeQuery, { immediate: true })

async function handleLogout() {
  try {
    await logoutApi()
  } catch (e) {
    // 10002/网络异常已由 request.js 统一提示；这里无论如何都要完成本地退出
  }
  userStore.clear()
  notificationStore.clear() // 阶段六 minor ④:清角标,防下一账号看到残留未读数
  router.replace('/login')
}
</script>

<style scoped>
.admin-layout {
  display: flex;
  min-height: 100vh;
  background: #f7f9fc;
}

.admin-aside {
  width: 208px;
  flex-shrink: 0;
  background: #fff;
  border-right: 1px solid #edf0f4;
  transition: background-color 0.3s ease;
}

/* 简约侧边栏：品牌字用低饱和蓝，去掉渐变装饰 */
.admin-logo {
  height: 60px;
  display: flex;
  align-items: center;
  padding: 0 20px;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.5px;
  color: #1f2733;
  border-bottom: 1px solid #f3f5f8;
}

.admin-menu {
  border-right: none;
  padding: 10px 10px 16px;
  /* el-menu 用令牌接管（覆盖 EP 默认/深色变量） */
  --el-menu-bg-color: transparent;
  --el-menu-text-color: #5a6474;
  --el-menu-hover-bg-color: #f5f7fb;
  --el-menu-hover-text-color: #1f2733;
  --el-menu-active-color: #3f63c4;
  --el-menu-item-height: 40px;
}

/* 菜单项：圆角 + 淡蓝选中块（克制，不加左侧色条） */
.admin-menu :deep(.el-menu-item) {
  margin-bottom: 2px;
  padding-left: 14px !important;
  padding-right: 12px;
  border-radius: 8px;
  font-size: 13px;
}

.admin-menu :deep(.el-menu-item.is-active) {
  background: #eef3fc;
  font-weight: 500;
}

/* 分组标签：鲜艳蓝色 + 小字号加粗，与深灰的可点击菜单项形成明确对比 */
.admin-menu :deep(.el-menu-item-group__title) {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 16px 14px 6px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.8px;
  line-height: 1;
  color: #2f6fed;
}

/* 蓝色圆点进一步表明"这是分类标签，不是菜单项" */
.admin-menu :deep(.el-menu-item-group__title::before) {
  content: '';
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #7fa3f2;
}

.admin-menu :deep(.el-menu-item-group:first-child .el-menu-item-group__title) {
  padding-top: 4px;
}

.admin-menu {
  max-height: calc(100vh - 60px);
  overflow-y: auto;
}

/* 顶栏「内容处置」：低饱和蓝底，区别于普通文字按钮 */
.quick-dispose {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 32px;
  padding: 0 12px;
  border: none;
  border-radius: 8px;
  background: #eef3fc;
  color: #3f63c4;
  font-size: 13px;
  transition: background-color 0.15s ease;
}

.quick-dispose:hover,
.quick-dispose:focus {
  background: #e2ebfa;
  color: #3f63c4;
}

.admin-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.admin-top {
  height: 56px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 0 24px;
  background: #fff;
  border-bottom: 1px solid #edf0f4;
}

.admin-title {
  font-size: 15px;
  font-weight: 600;
  color: #1f2733;
}

.admin-actions {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.back-link {
  color: var(--text-2);
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  transition: color 0.2s ease;
}

.back-link:hover {
  color: var(--accent);
}

.admin-content {
  flex: 1;
  padding: 24px 28px 40px;
  overflow: auto;
}

/* ===== 移动端回退(阶段六 2.2,NFR-U-002):≤900px 侧栏折叠为顶部横向菜单条 =====
   固定 200px 侧栏在 375px 下只剩 175px 内容区,表格不可用;照 UserLayout 同款思路 */
@media (max-width: 900px) {
  .admin-layout {
    flex-direction: column;
  }

  .admin-aside {
    width: 100%;
    border-right: none;
    border-bottom: 1px solid var(--border);
  }

  .admin-menu {
    display: flex;
    flex-wrap: wrap;
    overflow-x: auto;
    max-height: none;
  }

  /* 移动端把分组拆平：标题隐藏，各分组列表横向并排 */
  .admin-menu :deep(.el-menu-item-group) {
    display: contents;
  }

  .admin-menu :deep(.el-menu-item-group__title) {
    display: none;
  }

  .admin-menu :deep(.el-menu-item-group__list) {
    display: flex;
  }

  .admin-content {
    padding: 12px;
  }
}
</style>

<!-- ⭐ 管理端/审核端统一视觉层（非 scoped，但全部挂在 .admin-layout 下，不会泄漏到用户端） -->
<style>
/* ============================================================================
   设计基调：浅白底 + 低饱和蓝 + 卡片 + 宽松留白 + 柔和分割线
   ----------------------------------------------------------------------------
   ⭐ 为什么做成"布局级主题"而不是逐个页面改样式：
      管理端/审核端有 11 个页面，几乎都用 el-table / el-tag / el-button / el-input。
      逐页复制一份 CSS，改一次颜色要改 11 处，早晚会漂移。
      把它们共用的 Element Plus 令牌在这一层重设，所有页面自动统一；
      页面自己的 scoped 样式只负责"这一页特有的排版"，不再重复定义颜色与圆角。
   ========================================================================== */
.admin-layout {
  /* Element Plus 主色：低饱和蓝（含 hover/plain 需要的浅色阶，否则 EP 会用默认亮蓝） */
  --el-color-primary: #4e74d9;
  --el-color-primary-light-3: #7f97e4;
  --el-color-primary-light-5: #a3b5ec;
  --el-color-primary-light-7: #c7d4f3;
  --el-color-primary-light-8: #d9e2f7;
  --el-color-primary-light-9: #eef3fc;
  --el-color-primary-dark-2: #3f63c4;

  /* 文本与分隔线：层级清晰、克制 */
  --el-text-color-primary: #1f2733;
  --el-text-color-regular: #5a6474;
  --el-text-color-secondary: #98a2b3;
  --el-text-color-placeholder: #b3bbc8;
  --el-border-color: #e5e9f0;
  --el-border-color-light: #edf0f4;
  --el-border-color-lighter: #f3f5f8;

  /* 圆角统一：控件 8px */
  --el-border-radius-base: 8px;
  --el-border-radius-small: 6px;

  /* 表格：柔和表头 + 淡色 hover */
  --el-table-border-color: #f3f5f8;
  --el-table-header-bg-color: #fafbfc;
  --el-table-header-text-color: #98a2b3;
  --el-table-row-hover-bg-color: #f7f9fc;
  --el-table-text-color: #1f2733;

  font-size: 13px;
}

/* ---- 内容区通用排版 ---- */
.admin-layout .admin-content {
  color: #1f2733;
}

.admin-layout .admin-content .toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
}

/* ---- 表格：去掉硬线、宽松行距 ---- */
.admin-layout .admin-content .el-table {
  font-size: 13px;
  background: transparent;
}

.admin-layout .admin-content .el-table th.el-table__cell {
  background: #fafbfc;
  border-bottom: 1px solid #edf0f4;
  color: #98a2b3;
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0.2px;
}

.admin-layout .admin-content .el-table td.el-table__cell {
  /* ⚠️ 只留上下内边距：横向留白由 .cell 的默认 12px 提供。
     若这里再加 12px，70px 宽的 ID 列只剩 22px —— 三位数会被拆成两行（42 / 8）。 */
  padding: 14px 0;
  border-bottom: 1px solid #f3f5f8;
}

/* 覆盖 Element Plus 默认的 word-break: break-all（它会把数字逐位拆开） */
.admin-layout .admin-content .el-table .cell {
  word-break: normal;
  overflow-wrap: break-word;
}

/* ⭐ ID 列：无论多窄都不许折行（配合 el-table-column 的 class-name="col-id"） */
.admin-layout .admin-content .el-table .col-id .cell {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.admin-layout .admin-content .el-table__inner-wrapper::before {
  display: none;
}

.admin-layout .admin-content .el-table__row:last-child td.el-table__cell {
  border-bottom: none;
}

/* ---- 标签：柔和色块（覆盖各 type 的默认高饱和配色） ---- */
.admin-layout .admin-content .el-tag {
  border-radius: 6px;
  font-weight: 400;
  border-color: transparent;
}

.admin-layout .admin-content .el-tag--primary {
  --el-tag-bg-color: #eef3fc;
  --el-tag-text-color: #3f63c4;
  --el-tag-border-color: transparent;
}

.admin-layout .admin-content .el-tag--success {
  --el-tag-bg-color: #eaf7f0;
  --el-tag-text-color: #2e9e6b;
  --el-tag-border-color: transparent;
}

.admin-layout .admin-content .el-tag--warning {
  --el-tag-bg-color: #fdf4e7;
  --el-tag-text-color: #b3771f;
  --el-tag-border-color: transparent;
}

.admin-layout .admin-content .el-tag--danger {
  --el-tag-bg-color: #fdf0ef;
  --el-tag-text-color: #c9655f;
  --el-tag-border-color: transparent;
}

.admin-layout .admin-content .el-tag--info {
  --el-tag-bg-color: #f3f5f8;
  --el-tag-text-color: #7a8598;
  --el-tag-border-color: transparent;
}

/* ---- 按钮：圆角适中、高度统一 ---- */
.admin-layout .admin-content .el-button {
  border-radius: 8px;
  font-weight: 400;
}

/* 只统一"常规尺寸"按钮：表格里的小按钮保持紧凑，不被拉高 */
.admin-layout .admin-content .el-button:not(.is-text):not(.is-link):not(.el-button--small) {
  height: 34px;
  padding: 0 16px;
}

.admin-layout .admin-content .el-button--small {
  border-radius: 6px;
}

.admin-layout .admin-content .el-button.is-link {
  padding: 4px 8px;
  border-radius: 6px;
}

.admin-layout .admin-content .el-button.is-link:hover {
  background: #eef3fc;
}

/* ---- 输入类控件：柔和描边 + 8px 圆角 ---- */
.admin-layout .admin-content .el-input__wrapper,
.admin-layout .admin-content .el-textarea__inner,
.admin-layout .admin-content .el-select__wrapper {
  border-radius: 8px;
  box-shadow: 0 0 0 1px #e5e9f0 inset;
}

.admin-layout .admin-content .el-input__wrapper:hover,
.admin-layout .admin-content .el-select__wrapper:hover {
  box-shadow: 0 0 0 1px #cfd7e3 inset;
}

/* ---- 卡片：审核队列 / AI 识别结果 / 内容处置 等列表项统一成白卡 ---- */
.admin-layout .admin-content .task-card,
.admin-layout .admin-content .label-card,
.admin-layout .admin-content .section-card,
.admin-layout .admin-content .detail-card {
  background: #fff;
  border: 1px solid #edf0f4;
  border-radius: 14px;
  box-shadow: 0 1px 2px rgba(16, 24, 40, 0.04);
  padding: 16px 18px;
  margin-bottom: 12px;
  transition: border-color 0.15s ease, box-shadow 0.15s ease, transform 0.15s ease;
}

.admin-layout .admin-content .task-card:hover,
.admin-layout .admin-content .label-card:hover {
  border-color: #d9e2f7;
  box-shadow: 0 4px 14px rgba(16, 24, 40, 0.06);
  transform: translateY(-1px);
}

/* ---- 次级文本与失败态 ---- */
.admin-layout .admin-content .failed-text,
.admin-layout .admin-content .list-sentinel,
.admin-layout .admin-content .muted {
  color: #98a2b3;
  font-size: 12px;
}

.admin-layout .admin-content .list-failed {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
  padding: 48px 0;
}

/* ---- ID 不允许折行 ----
   ⭐ 管理端大量出现"帖子 #1234""操作人 #88"这类标识。容器是 flex-wrap 或表格单元格，
      一旦宽度不够，`#` 与数字会被拆到两行、甚至数字被逐位换行 —— 极难阅读。
      这里对所有"承载 ID 的元信息"统一 nowrap；表格单元格用 keep-all，
      避免 `#88（admin）` 这种片段在中文之间被断开。 */
.admin-layout .admin-content .task-type,
.admin-layout .admin-content .card-sub,
.admin-layout .admin-content .label-sub,
.admin-layout .admin-content .topic-code,
.admin-layout .admin-content .dialog-user {
  white-space: nowrap;
}

.admin-layout .admin-content .el-table td.el-table__cell {
  word-break: keep-all;
}
/* ---- 分页/加载条：去装饰 ---- */
.admin-layout .admin-content .el-loading-mask {
  background: rgba(255, 255, 255, 0.7);
}
</style>

<!-- ============================================================================
     管理端弹窗统一视觉（全局，不带 scoped）
     ----------------------------------------------------------------------------
     Element Plus 的 el-dialog 会 teleport 到 body，落在 .admin-layout 之外，
     因此不能复用上面的布局级作用域。这里用 .admin-modal 作为唯一挂载点：
     处置用户 / 内容处置 / 学校编辑等弹窗只需加一个 class，即得到同一套
     圆角、阴影、标题层级、按钮主次与控件样式。
     ========================================================================== -->
<style>
.admin-modal.el-dialog {
  max-width: calc(100vw - 32px);
  padding: 0;
  border-radius: 16px;
  overflow: hidden;
  box-shadow: 0 24px 60px rgba(16, 24, 40, 0.16), 0 2px 8px rgba(16, 24, 40, 0.05);
}

.admin-modal .el-dialog__header {
  margin: 0;
  padding: 22px 26px 0;
}

.admin-modal .el-dialog__headerbtn {
  top: 14px;
  right: 14px;
  width: 32px;
  height: 32px;
  border-radius: 8px;
}

.admin-modal .el-dialog__headerbtn:hover {
  background: #f4f6fa;
}

.admin-modal .el-dialog__headerbtn .el-dialog__close {
  color: #98a2b3;
}

.admin-modal .el-dialog__body {
  padding: 16px 26px 8px;
  /* 内容处置可能带多张图片：限制高度并在弹窗内滚动，避免按钮被挤出视口 */
  max-height: calc(100vh - 220px);
  overflow-y: auto;
}

.admin-modal .el-dialog__footer {
  padding: 12px 26px 22px;
}

/* ---- 标题层级：标题加粗，说明文字弱化 ---- */
.admin-modal .modal-head {
  padding-right: 28px;
}

.admin-modal .modal-title {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  letter-spacing: 0.2px;
  color: #1f2733;
}

.admin-modal .modal-sub {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: #98a2b3;
}

/* ---- 字段 ---- */
.admin-modal .field-block {
  margin-top: 16px;
}

.admin-modal .field-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
}

.admin-modal .field-label {
  font-size: 13px;
  font-weight: 500;
  color: #5a6474;
}

.admin-modal .field-label em {
  margin-left: 4px;
  font-style: normal;
  font-weight: 400;
  color: #98a2b3;
}

.admin-modal .field-hint {
  font-size: 12px;
  color: #98a2b3;
}

/* ---- 分段选择：选中为项目统一低饱和蓝 ---- */
.admin-modal .segmented {
  display: flex;
  gap: 4px;
  padding: 4px;
  border-radius: 10px;
  background: #f4f6fa;
}

.admin-modal .segmented .seg {
  flex: 1;
  height: 32px;
  padding: 0 6px;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: #5a6474;
  font-size: 13px;
  line-height: 32px;
  cursor: pointer;
  transition: background-color 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}

.admin-modal .segmented .seg:hover {
  color: #3f63c4;
}

.admin-modal .segmented .seg.is-active {
  background: #4e74d9;
  color: #fff;
  font-weight: 500;
  box-shadow: 0 1px 3px rgba(78, 116, 217, 0.28);
}

/* ---- 输入控件：柔和圆角、统一描边 ---- */
.admin-modal .el-input__wrapper,
.admin-modal .el-select__wrapper {
  border-radius: 8px;
  box-shadow: 0 0 0 1px #e5e9f0 inset;
}

.admin-modal .el-input__wrapper:hover,
.admin-modal .el-select__wrapper:hover {
  box-shadow: 0 0 0 1px #cfd7e3 inset;
}

.admin-modal .el-textarea__inner {
  padding: 10px 12px;
  border-radius: 10px;
  box-shadow: 0 0 0 1px #e5e9f0 inset;
  font-size: 13px;
  line-height: 1.7;
  resize: vertical;
}

.admin-modal .el-textarea__inner:focus {
  box-shadow: 0 0 0 1px #4e74d9 inset, 0 0 0 3px rgba(78, 116, 217, 0.12);
}

/* ---- 底部按钮：主次分明 ---- */
.admin-modal .modal-footer {
  display: flex;
  align-items: center;
  gap: 12px;
}

.admin-modal .footer-note {
  font-size: 12px;
  color: #98a2b3;
}

.admin-modal .footer-actions {
  display: inline-flex;
  gap: 10px;
  margin-left: auto;
}

.admin-modal .btn-cancel {
  height: 36px;
  padding: 0 18px;
  border: 1px solid #e5e9f0;
  border-radius: 8px;
  background: #fff;
  color: #5a6474;
}

.admin-modal .btn-cancel:hover,
.admin-modal .btn-cancel:focus {
  border-color: #cfd7e3;
  background: #fafbfc;
  color: #1f2733;
}

.admin-modal .btn-confirm {
  height: 36px;
  padding: 0 20px;
  border: none;
  border-radius: 8px;
  background: #4e74d9;
  color: #fff;
  font-weight: 500;
}

.admin-modal .btn-confirm:hover,
.admin-modal .btn-confirm:focus {
  background: #3f63c4;
  color: #fff;
}

.admin-modal .btn-confirm.is-disabled,
.admin-modal .btn-confirm.is-disabled:hover {
  background: #a3b5ec;
  color: #fff;
}
</style>
