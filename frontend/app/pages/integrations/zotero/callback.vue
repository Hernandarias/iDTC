<script setup lang="ts">
definePageMeta({ layout: false })
const { t } = useI18n()

onMounted(() => {
  const query = new URLSearchParams(window.location.search)
  const message = {
    type: 'idtc:zotero-oauth',
    attemptId: query.get('attemptId'),
    oauthToken: query.get('oauth_token'),
    oauthVerifier: query.get('oauth_verifier'),
  }
  window.history.replaceState(null, '', window.location.pathname)
  if (window.opener) {
    window.opener.postMessage(message, window.location.origin)
  }
})
</script>

<template>
  <main class="login-page">
    <section class="panel simple-card">
      <h1>{{ t('zotero.callbackTitle') }}</h1>
      <p>{{ t('zotero.callbackHelp') }}</p>
    </section>
  </main>
</template>
