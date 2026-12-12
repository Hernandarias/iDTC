<script setup lang="ts">
const { locale, locales, localeCodes, setLocale } = useI18n()
const switchLocalePath = useSwitchLocalePath()

async function changeLocale(event: Event): Promise<void> {
  const requestedLocale = (event.target as HTMLSelectElement).value
  const nextLocale = localeCodes.value.find((code) => code === requestedLocale)
  if (!nextLocale) {
    return
  }
  const path = switchLocalePath(nextLocale)
  await setLocale(nextLocale)
  if (path) {
    await navigateTo(path)
  }
}
</script>

<template>
  <label class="language-switcher">
    <span
      class="material-symbols-rounded"
      aria-hidden="true"
    >
      language
    </span>
    <span class="sr-only">{{ $t('common.language') }}</span>
    <select
      :value="locale"
      :aria-label="$t('common.language')"
      @change="changeLocale"
    >
      <option
        v-for="item in locales"
        :key="item.code"
        :value="item.code"
      >
        {{ item.name }}
      </option>
    </select>
  </label>
</template>
