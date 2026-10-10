import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';

export const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
export function ownerOf(file, rules) {
  const normalized = file.replaceAll('\\', '/');
  const matches = rules.filter(rule => rule.path.endsWith('/') ? normalized.startsWith(rule.path) : normalized === rule.path);
  matches.sort((a, b) => b.path.length - a.path.length);
  if (matches.length > 1 && matches[0].path.length === matches[1].path.length && matches[0].owner !== matches[1].owner) {
    throw new Error(`Ambiguous ownership: ${file}`);
  }
  return matches[0]?.owner ?? null;
}
export function findViolations(files, rules, member) {
  return files.filter(file => !ownerOf(file, rules) || (member && ownerOf(file, rules) !== member));
}
function git(args) {
  return execFileSync('git', args, { cwd: root, encoding: 'utf8' }).split('\0').filter(Boolean);
}
export function repositoryFiles() {
  return [...new Set(git(['ls-files', '--cached', '--others', '--exclude-standard', '-z']))]
    .filter(file => fs.existsSync(path.join(root, file))).sort();
}
function purpose(file, config) {
  return config.descriptions[file] ?? (file.startsWith('docs/team/') ? '本成员分工、验收与文件清单' : file.startsWith('docs/') ? '项目文档' : '按文件名承担对应工程职责；变更由所属成员审核');
}
function generatedSection(member, files, config) {
  const owned = files.filter(file => ownerOf(file, config.rules) === member);
  return [
    '<!-- ownership:start -->',
    '## 当前精确文件清单',
    '',
    '此清单由 `npm run docs:ownership` 生成；新增文件仍由对应模块负责人拥有。修改本模块的新文件后重新生成即可，不必修改公共归属配置。',
    '',
    '| 文件 | 职责 |',
    '|---|---|',
    ...owned.map(file => `| \`${file}\` | ${purpose(file, config)} |`),
    '',
    '<!-- ownership:end -->',
  ].join('\n');
}
export function run(args) {
  const config = JSON.parse(fs.readFileSync(path.join(root, 'config/ownership.json'), 'utf8'));
  const files = repositoryFiles();
  const write = args.includes('--write');
  const memberIndex = args.indexOf('--member');
  const baseIndex = args.indexOf('--base');
  const member = memberIndex < 0 ? null : args[memberIndex + 1];
  if (memberIndex >= 0 && !Object.hasOwn(config.members, member)) throw new Error('--member must be A, B, C, D or E');
  if (baseIndex >= 0 && (!args[baseIndex + 1] || args[baseIndex + 1].startsWith('-'))) throw new Error('--base requires a Git ref');
  let errors = findViolations(files, config.rules);
  if (errors.length) throw new Error(`Unassigned files:\n${errors.join('\n')}`);
  if (member) {
    // Resolve to a commit before passing it to diff. --no-renames checks BOTH old and new ownership.
    const ref = baseIndex < 0 ? 'HEAD' : args[baseIndex + 1];
    const base = execFileSync('git', ['rev-parse', '--verify', '--end-of-options', `${ref}^{commit}`], { cwd: root, encoding: 'utf8' }).trim();
    const changed = [...new Set([...git(['diff', '--no-renames', '--name-only', '-z', base, '--']), ...git(['ls-files', '--others', '--exclude-standard', '-z'])])];
    errors = findViolations(changed, config.rules, member);
    if (errors.length) throw new Error(`Member ${member} changed files owned by others:\n${errors.map(f => `${ownerOf(f, config.rules) ?? '?'}: ${f}`).join('\n')}`);
    console.log(`Member ${member}: ${changed.length} changed files are within ownership.`);
  }
  for (const [id, value] of Object.entries(config.members)) {
    const target = path.join(root, value.document);
    const before = fs.readFileSync(target, 'utf8');
    const block = generatedSection(id, files, config);
    const pattern = /<!-- ownership:start -->[\s\S]*?<!-- ownership:end -->/;
    const after = pattern.test(before) ? before.replace(pattern, block) : before.trimEnd() + '\n\n' + block + '\n';
    if (before !== after) {
      if (write) fs.writeFileSync(target, after);
      else throw new Error(`${value.document} file list is stale. Run npm run docs:ownership.`);
    }
  }
  console.log(`Ownership verified: ${files.length} files, five member inventories${write ? ' synchronized' : ''}.`);
}
if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try { run(process.argv.slice(2)); } catch (error) { console.error(error.message); process.exitCode = 1; }
}
