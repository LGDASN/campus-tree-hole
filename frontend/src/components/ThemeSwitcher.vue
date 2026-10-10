<template>
  <el-dropdown trigger="click" @command="handleCommand">
    <button class="theme-trigger tap-target" type="button" title="切换主题">
      <el-icon :size="17"><Brush /></el-icon>
    </button>
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item v-for="t in THEMES" :key="t.key" :command="t.key">
          <span class="theme-item">
            <el-icon :size="14"><component :is="t.icon" /></el-icon>
            <span class="theme-label">{{ t.label }}</span>
            <el-icon v-if="themeStore.current === t.key" class="theme-check" :size="14"><Check /></el-icon>
          </span>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup>
import { Brush, Check } from '@element-plus/icons-vue'
import { THEMES, useThemeStore } from '@/stores/theme'

const themeStore = useThemeStore()

function handleCommand(key) {
  themeStore.setTheme(key)
}
</script>

<style scoped>
.theme-trigger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border);
  border-radius: 50%;
  background: var(--surface);
  color: var(--text-2);
  cursor: pointer;
  transition: color 0.2s ease, transform 0.2s ease, background-color 0.2s ease;
}

.theme-trigger:hover {
  color: var(--accent);
  transform: rotate(24deg);
}

.theme-item {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 110px;
}

.theme-label {
  flex: 1;
}

.theme-check {
  color: var(--accent);
}
</style>
