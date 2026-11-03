<template>
  <section class="resume-workspace"><header class="workspace-head"><div><span class="eyebrow">CAREER STUDIO / 简历工作台</span><h1><slot name="title">让每一次投递，都有一份合适的简历</slot></h1><p><slot name="description">从真实经历出发，为目标岗位组织重点。</slot></p></div><slot name="actions" /></header><slot /></section>
</template>
<style scoped>
.resume-workspace{max-width:1440px;margin:0 auto;padding:30px 24px 60px;color:#294436}.workspace-head{display:flex;align-items:center;justify-content:space-between;gap:20px;margin-bottom:26px}.eyebrow{font-size:10px;letter-spacing:1.8px;color:#718375}h1{font-size:28px;line-height:1.45;font-weight:600;margin:10px 0}p{color:#728075;font-size:14px;margin:0;line-height:1.8}@media(max-width:640px){.resume-workspace{padding:20px 12px}h1{font-size:23px}.workspace-head{align-items:flex-start;flex-direction:column}}
</style>
