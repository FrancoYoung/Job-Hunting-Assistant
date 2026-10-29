#!/usr/bin/env node
/** D's local acceptance launcher. No shared Vite config mutation, no external exposure. */
import { fileURLToPath } from 'node:url'
import { createServer } from '../../../../frontend/node_modules/vite/dist/node/index.js'

const root = fileURLToPath(new URL('../../../../frontend/', import.meta.url))
const backend = new URL(process.env.RESUME_BACKEND_ORIGIN || 'http://127.0.0.1:18083')
if (backend.protocol !== 'http:' || !['127.0.0.1', 'localhost', '[::1]'].includes(backend.hostname) ||
    backend.username || backend.password || backend.pathname !== '/' || backend.search || backend.hash) {
  throw new Error('Use an HTTP loopback backend origin without credentials or path')
}
const port = Number(process.env.RESUME_FRONTEND_PORT || '5175')
if (!Number.isInteger(port) || port < 1024 || port > 65535) throw new Error('Invalid local frontend port')
const server = await createServer({ root, configFile: root + 'vite.config.ts',
  server: { host: '127.0.0.1', port, strictPort: true, proxy: { '/api': { target: backend.origin, changeOrigin: true } } } })
await server.listen()
server.printUrls()
for (const signal of ['SIGTERM', 'SIGINT']) process.once(signal, async () => { await server.close(); process.exit(0) })
