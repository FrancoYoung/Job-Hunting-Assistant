<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
import { ResumeCopilotPanel, ResumeScorePanel } from '@/modules/ai-tools'
const links = [{"to":"/resumes","title":"我的简历"},{"to":"/resumes/editor","title":"简历工作台"},{"to":"/resumes/versions","title":"简历版本"}]
</script>
<template>
  <ModuleWorkspace owner="D" title="简历工作台" description="编辑、AI 候选预览及确认保存" endpoint="/api/resume/status" :links="links">
    <ResumeCopilotPanel /><ResumeScorePanel />
  </ModuleWorkspace>
</template>
