// Compile the component for the client while rendering into the in-memory Vue renderer.
export default { name: 'vue-renderer', viteEnvironment: 'client', setup() { return { teardown() {} } } }
