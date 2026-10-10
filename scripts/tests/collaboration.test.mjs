import test from 'node:test';
import assert from 'node:assert/strict';
import { ownerOf, findViolations } from '../ownership.mjs';
import { frontendViolations, backendViolations } from '../check-boundaries.mjs';

const rules = [{ path: 'frontend/', owner: 'A' }, { path: 'frontend/src/modules/profile/', owner: 'B' }];
test('specific ownership overrides public parent and normalizes Windows paths', () => {
  assert.equal(ownerOf('frontend\\src\\modules\\profile\\New.vue', rules), 'B');
  assert.equal(ownerOf('unassigned.txt', rules), null);
  assert.deepEqual(findViolations(['frontend/package.json', 'frontend/src/modules/profile/New.vue'], rules, 'B'), ['frontend/package.json']);
});
test('a rename checks both the removed and new file ownership', () => {
  assert.deepEqual(findViolations(['frontend/package.json', 'frontend/src/modules/profile/package.json'], rules, 'B'), ['frontend/package.json']);
});
test('frontend only allows public imports across modules including dynamic imports', () => {
  const file = 'frontend/src/modules/resume/pages/Editor.vue';
  assert.equal(frontendViolations(file, '<script setup lang="ts">import { Panel } from "@/modules/ai-tools"</script>').length, 0);
  assert.equal(frontendViolations(file, '<script>import Panel from "../../ai-tools/components/Panel.vue"</script>').length, 1);
  assert.equal(frontendViolations(file, '<script>const x = import("@/modules/profile/api/client")</script>').length, 1);
  assert.equal(frontendViolations(file, '<script>// import x from "@/modules/profile/internal"</script>').length, 0);
});
test('backend rejects internal imports and fully qualified references', () => {
  const file = 'backend/src/main/java/com/jobassistant/modules/resume/service/ResumeService.java';
  assert.equal(backendViolations(file, 'import com.jobassistant.modules.profile.api.ProfileApi;').length, 0);
  assert.equal(backendViolations(file, 'import com.jobassistant.modules.profile.service.ProfileService;').length, 1);
  assert.equal(backendViolations(file, 'com.jobassistant.modules.profile.repository.ProfileRepository repo;').length, 1);
});
