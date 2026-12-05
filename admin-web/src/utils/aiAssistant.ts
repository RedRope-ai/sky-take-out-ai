export const FLOATING_KEY = 'floatingEnabled'

export interface ChatAction {
  type: string
  label: string
  url: string
  fileName: string
  expiresAt: string
}

export interface ChatMessage {
  id: string
  role: 'user' | 'assistant'
  text: string
  status: 'ok' | 'loading' | 'error'
  actions: ChatAction[]
  sources: string[]
  retryText: string
  requestId?: string
}

export function readFloating(raw: string | null): boolean {
  return raw !== 'false'
}

export function sessionKey(adminId: string): string {
  return 'skyAiSession:' + adminId
}

export function clamp(value: number, min: number, max: number): number {
  if (max < min) {
    return min
  }
  return Math.min(max, Math.max(min, value))
}

export function snapToEdge(x: number, size: number, viewport: number, margin: number): number {
  if (x + size / 2 < viewport / 2) {
    return margin
  }
  return Math.max(margin, viewport - size - margin)
}

export function readBlobText(blob: Blob): Promise<string> {
  return new Promise(resolve => {
    const reader = new FileReader()
    reader.onload = () => resolve(String(reader.result || ''))
    reader.onerror = () => resolve('')
    reader.readAsText(blob)
  })
}

export function fileNameFrom(header: string, fallback: string): string {
  if (!header) {
    return fallback
  }
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(header)
  if (encoded) {
    return decodeURIComponent(encoded[1])
  }
  const plain = /filename="?([^";]+)"?/i.exec(header)
  return plain ? plain[1] : fallback
}
