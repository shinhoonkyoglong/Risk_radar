<template>
  <div class="page">
    <section class="card">
      <h1>페이지를 찾을 수 없습니다</h1>
      <RouterLink :to="{ name: 'dashboard' }" class="btn">처음으로</RouterLink>
    </section>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  min-height: 100vh;
  place-items: center;
}

.card {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-4);
}
</style>
