<script setup lang="ts">
import { parseInlineMarkdownLinks } from '~/utils/form-rich-text'

const props = defineProps<{ text: string }>()
const segments = computed(() => parseInlineMarkdownLinks(props.text))
</script>

<template>
  <template
    v-for="(segment, index) in segments"
    :key="index"
  >
    <a
      v-if="segment.kind === 'link'"
      :href="segment.href"
      class="form-inline-link"
      target="_blank"
      rel="noopener noreferrer"
      @click.stop
    >
      {{ segment.text }}
    </a>
    <template v-else>{{ segment.text }}</template>
  </template>
</template>
