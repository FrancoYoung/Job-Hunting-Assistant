/** Only references are exchanged; these values never grant access without server-side ownership checks. */
export function isOpaqueReference(value: unknown): value is string {
  return typeof value === 'string' && value.length >= 1 && value.length <= 128 && !/[\u0000-\u001f\u007f]/.test(value)
}

/** IDs minted by A are UUIDs. Reject route arrays, external URLs, and ambiguous encoded separators. */
export function isWorkflowId(value: unknown): value is string {
  return typeof value === 'string' && value.length === 36 && /^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(value)
}

export function isResolutionToken(value: unknown): value is string {
  return typeof value === 'string' && value.length >= 1 && value.length <= 512 && !/[\u0000-\u001f\u007f]/.test(value)
}
