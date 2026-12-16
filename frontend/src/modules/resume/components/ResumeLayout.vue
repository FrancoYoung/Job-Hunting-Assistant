<template>
  <section class="resume-workspace" aria-labelledby="studio-page-title">
    <div class="studio-frame">
      <header class="workspace-head">
        <div>
          <h1 id="studio-page-title"><slot name="title" /></h1>
          <p v-if="$slots.description"><slot name="description" /></p>
        </div>
        <slot name="actions" />
      </header>
      <slot />
    </div>
  </section>
</template>

<style scoped>
.resume-workspace {
  --studio-ink: #18324c;
  --studio-muted: #4b6077;
  --studio-accent: var(--header-accent, #2056be);
  --studio-line: #b7cde294;
  --studio-wash: #e7f1ff99;
  --studio-glass: linear-gradient(118deg, #ffffffd4, #f6fbffad 62%, #edf5ff9c);
  --studio-shadow: inset 0 1px 1px #fff, 0 5px 20px #426e9c14;
  --studio-blur: var(--glass-blur, blur(18px) saturate(1.18));
  min-height: calc(100vh - 112px);
  color: var(--studio-ink);
  background:
    radial-gradient(ellipse 54rem 29rem at 98% 0, #bfd7f7, transparent 90%),
    radial-gradient(ellipse 40rem 34rem at 0 34rem, #d1e9f5, transparent 86%),
    linear-gradient(130deg, #e6f1fd, #f1f6fe 60%, #e3effb);
}
.studio-frame { width: var(--header-frame); margin-inline: auto; padding: 24px 0 48px; }
.workspace-head { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-bottom: 18px; }
.workspace-head h1 { margin: 0; font-size: clamp(27px, 2.25vw, 35px); line-height: 1.3; letter-spacing: -.035em; }
.workspace-head p { margin: 6px 0 0; color: var(--studio-muted); font-size: 14px; line-height: 1.7; }
@media (prefers-reduced-transparency: reduce) {
  .resume-workspace { --studio-blur: none; --studio-glass: #f5f9ff; }
}
</style>
