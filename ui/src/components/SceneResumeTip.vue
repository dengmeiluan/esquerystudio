<template>
  <!-- 全站统一左下浮层恢复提示壳（路由级工作现场 + 迁移作业级恢复单源合一） -->
  <div v-if="show" class="srt" :style="{ width }" role="status" aria-live="polite">
    <div class="srt-tx">
      {{ prefix }}<b>{{ label }}</b><span v-if="suffix">{{ suffix }}</span>
    </div>
    <div class="srt-acts">
      <button type="button" class="btn sm primary srt-go" @click="emit('resume')">{{ actionText }}</button>
      <button
        type="button"
        class="btn sm ghost srt-x"
        :aria-label="closeAriaLabel"
        v-tip="'关闭'"
        @click="emit('close')"
      >关闭</button>
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(defineProps<{
  show: boolean;
  label: string;
  prefix?: string;
  suffix?: string;
  actionText?: string;
  closeAriaLabel?: string;
  width?: string;
}>(), {
  prefix: '上次工作现场',
  suffix: '',
  actionText: '继续上次',
  closeAriaLabel: '关闭「上次工作现场」提示',
  width: '220px',
});

const emit = defineEmits<{ (e: 'resume'): void; (e: 'close'): void }>();
</script>

<style scoped>
.srt {
  position: fixed;
  left: 12px;
  bottom: 12px;
  z-index: var(--z-receipt);
  display: flex;
  flex-direction: column;
  gap: var(--sp-1h);
  padding: var(--sp-2);
  background: var(--bg1);
  border: 1px solid var(--line-strong);
  border-radius: var(--r-m);
  box-shadow: var(--shadow-pop);
}
.srt-tx {
  font-size: var(--fs-xs);
  color: var(--tx2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.srt-tx b {
  color: var(--tx0);
  font-weight: 600;
  margin-left: var(--sp-1);
}
.srt-acts {
  display: flex;
  gap: var(--sp-1);
}
.srt-go {
  flex: 1 1 auto;
}
.srt-x {
  flex: none;
}
</style>
