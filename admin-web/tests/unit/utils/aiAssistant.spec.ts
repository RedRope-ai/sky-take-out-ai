import { clamp, fileNameFrom, readFloating, sessionKey, snapToEdge } from '@/utils/aiAssistant'

describe('ai assistant state', () => {
  it('keeps the floating switch on unless it is explicitly false', () => {
    expect(readFloating(null)).toBe(true)
    expect(readFloating('true')).toBe(true)
    expect(readFloating('false')).toBe(false)
  })

  it('isolates saved sessions by administrator id', () => {
    expect(sessionKey('1')).toBe('skyAiSession:1')
    expect(sessionKey('1')).not.toBe(sessionKey('2'))
  })

  it('snaps the ball to a safe edge and keeps windows inside the viewport', () => {
    expect(snapToEdge(10, 56, 1000, 16)).toBe(16)
    expect(snapToEdge(800, 56, 1000, 16)).toBe(928)
    expect(clamp(9999, 0, 100)).toBe(100)
    expect(clamp(-5, 0, 100)).toBe(0)
  })

  it('reads the download file name from the response header', () => {
    expect(fileNameFrom("attachment; filename*=UTF-8''%E8%BF%90%E8%90%A5.xlsx", 'fallback.xlsx')).toBe('运营.xlsx')
    expect(fileNameFrom('', 'fallback.xlsx')).toBe('fallback.xlsx')
  })
})
