import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { pathToFileURL } from 'node:url';
import { repositoryFiles, root } from './ownership.mjs';

const localRequire = createRequire(path.join(root, 'frontend/package.json'));
// Use the frontend's locked parser, not a second repository-wide dependency.
const ts = localRequire('typescript');
export function frontendViolations(file, source) {
  const sourceModule = file.match(/^frontend\/src\/modules\/([^/]+)\//)?.[1];
  if (!sourceModule) return [];
  const code = file.endsWith('.vue') ? [...source.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/g)].map(m => m[1]).join('\n') : source;
  const ast = ts.createSourceFile(file, code, ts.ScriptTarget.Latest, true);
  const problems = [];
  function check(specifier) {
    let target;
    if (specifier.startsWith('@/')) target = path.posix.normalize('frontend/src/' + specifier.slice(2));
    else if (specifier.startsWith('.')) target = path.posix.normalize(path.posix.join(path.posix.dirname(file), specifier));
    else return;
    const match = target.match(/^frontend\/src\/modules\/([^/]+)(?:\/(.*))?$/);
    if (match && match[1] !== sourceModule && ![undefined, 'index', 'index.ts'].includes(match[2])) {
      problems.push(`${file}: cannot import internal module file ${specifier}`);
    }
  }
  function visit(node) {
    if ((ts.isImportDeclaration(node) || ts.isExportDeclaration(node)) && node.moduleSpecifier && ts.isStringLiteral(node.moduleSpecifier)) check(node.moduleSpecifier.text);
    if (ts.isCallExpression(node) && (node.expression.kind === ts.SyntaxKind.ImportKeyword || (ts.isIdentifier(node.expression) && node.expression.text === 'require'))) {
      if (node.arguments[0] && ts.isStringLiteral(node.arguments[0])) check(node.arguments[0].text);
      else problems.push(`${file}: dynamic non-literal imports require explicit public module wiring`);
    }
    ts.forEachChild(node, visit);
  }
  visit(ast);
  return problems;
}
export function backendViolations(file, source) {
  const sourceModule = file.match(/\/com\/jobassistant\/modules\/([^/]+)\//)?.[1];
  if (!sourceModule) return [];
  const clean = source.replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\n]*/g, '');
  const problems = [];
  for (const match of clean.matchAll(/com\.jobassistant\.modules\.([a-z]+)\.([a-zA-Z*][\w.*]*)/g)) {
    if (match[1] !== sourceModule && !match[2].startsWith('api.')) problems.push(`${file}: cross-module dependency must use api: ${match[0]}`);
  }
  return problems;
}
export function run() {
  const errors = [];
  for (const file of repositoryFiles()) {
    if (file.startsWith('frontend/src/') && /\.(ts|vue)$/.test(file)) errors.push(...frontendViolations(file, fs.readFileSync(path.join(root, file), 'utf8')));
    if (file.startsWith('backend/src/') && file.endsWith('.java')) errors.push(...backendViolations(file, fs.readFileSync(path.join(root, file), 'utf8')));
  }
  if (errors.length) throw new Error(errors.join('\n'));
  console.log('Module import boundaries verified.');
}
if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  try { run(); } catch (error) { console.error(error.message); process.exitCode = 1; }
}
