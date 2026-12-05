import { VuexModule, Module, Action, Mutation, getModule } from 'vuex-module-decorators'
import store from '@/store'
import Cookies from 'js-cookie'
import { askAdmin, chatErrorMessage } from '@/api/agent'
import { ChatMessage, FLOATING_KEY, readFloating, sessionKey } from '@/utils/aiAssistant'

let messageSeq = 0

function nextId(prefix: string): string {
  messageSeq += 1
  return prefix + Date.now().toString(36) + messageSeq.toString(36)
}

async function fetchTurn(sessionId: string, content: string, requestId: string) {
  try {
    const response = await askAdmin(content, sessionId, requestId)
    const body = response && response.data
    if (!body || body.code !== 1) {
      return {
        text: (body && body.msg) || '请求失败',
        status: 'error' as 'error',
        actions: [],
        sources: [] as string[],
        sessionId: '',
        retryText: content
      }
    }
    const data = body.data || {}
    return {
      text: data.answer || '没有得到回答',
      status: 'ok' as 'ok',
      actions: data.actions || [],
      sources: data.sources || [],
      sessionId: data.sessionId || '',
      retryText: ''
    }
  } catch (error) {
    return {
      text: chatErrorMessage(error),
      status: 'error' as 'error',
      actions: [],
      sources: [] as string[],
      sessionId: '',
      retryText: content
    }
  }
}

function adminId(): string {
  try {
    const raw = Cookies.get('user_info')
    if (!raw) {
      return ''
    }
    const info = JSON.parse(raw)
    return info && info.id ? String(info.id) : ''
  } catch (error) {
    return ''
  }
}

@Module({ dynamic: true, store, name: 'aiAssistant' })
class AiAssistant extends VuexModule {
  public floatingEnabled = true
  public windowOpen = false
  public sessionId = ''
  public messages: ChatMessage[] = []
  public sending = false
  public ready = false
  public adminId = ''

  @Mutation
  private SET_FLOATING(value: boolean) {
    this.floatingEnabled = value
  }

  @Mutation
  private SET_WINDOW(value: boolean) {
    this.windowOpen = value
  }

  @Mutation
  private SET_SESSION(value: string) {
    this.sessionId = value
  }

  @Mutation
  private SET_MESSAGES(value: ChatMessage[]) {
    this.messages = value
  }

  @Mutation
  private SET_SENDING(value: boolean) {
    this.sending = value
  }

  @Mutation
  private MARK_READY(id: string) {
    this.ready = true
    this.adminId = id
  }

  @Mutation
  private RESET_READY() {
    this.ready = false
    this.adminId = ''
  }

  @Action
  public bootstrap() {
    const id = adminId()
    if (this.ready && this.adminId === id) {
      return
    }
    this.SET_FLOATING(readFloating(localStorage.getItem(FLOATING_KEY)))
    this.SET_WINDOW(false)
    this.SET_SENDING(false)
    let sessionId = ''
    let messages: ChatMessage[] = []
    if (id) {
      const raw = localStorage.getItem(sessionKey(id))
      if (raw) {
        try {
          const saved = JSON.parse(raw)
          sessionId = saved.sessionId || ''
          messages = saved.messages || []
        } catch (error) {
          sessionId = ''
          messages = []
        }
      }
    }
    this.SET_SESSION(sessionId)
    this.SET_MESSAGES(messages)
    this.MARK_READY(id)
  }

  @Action
  public applyFloating(raw: string | null) {
    this.SET_FLOATING(readFloating(raw))
  }

  @Action
  public setFloating(value: boolean) {
    this.SET_FLOATING(value)
    localStorage.setItem(FLOATING_KEY, value ? 'true' : 'false')
    if (!value) {
      this.SET_WINDOW(false)
    }
  }

  @Action
  public toggleWindow() {
    this.SET_WINDOW(!this.windowOpen)
  }

  @Action
  public closeWindow() {
    this.SET_WINDOW(false)
  }

  @Action
  public newSession() {
    this.SET_SESSION('')
    this.SET_MESSAGES([])
    this.persist()
  }

  @Action
  public async send(text: string) {
    const content = (text || '').trim()
    if (!content || this.sending) {
      return
    }
    this.SET_SENDING(true)
    const pending = nextId('a')
    const requestId = nextId('r')
    const hint = content.indexOf('导出') >= 0 || content.indexOf('报表') >= 0 ? '正在生成报表' : '正在查询'
    const user: ChatMessage = {
      id: nextId('u'),
      role: 'user',
      text: content,
      status: 'ok',
      actions: [],
      sources: [],
      retryText: ''
    }
    const loading: ChatMessage = {
      id: pending,
      role: 'assistant',
      text: hint,
      status: 'loading',
      actions: [],
      sources: [],
      retryText: content,
      requestId
    }
    this.SET_MESSAGES(this.messages.concat([user, loading]))
    try {
      const result = await fetchTurn(this.sessionId, content, requestId)
      if (result.sessionId) {
        this.SET_SESSION(result.sessionId)
      }
      this.APPLY({
        id: pending,
        text: result.text,
        status: result.status,
        actions: result.actions,
        sources: result.sources,
        retryText: result.retryText,
        requestId
      })
    } finally {
      this.SET_SENDING(false)
      this.persist()
    }
  }

  @Action
  public async retry(assistantId: string) {
    if (this.sending) {
      return
    }
    const current = this.messages.find(item => item.id === assistantId)
    if (!current || !current.retryText) {
      return
    }
    const requestId = current.requestId || nextId('r')
    this.SET_SENDING(true)
    this.APPLY({
      id: assistantId,
      text: '正在查询',
      status: 'loading',
      actions: [],
      sources: [],
      retryText: current.retryText,
      requestId
    })
    try {
      const result = await fetchTurn(this.sessionId, current.retryText, requestId)
      if (result.sessionId) {
        this.SET_SESSION(result.sessionId)
      }
      this.APPLY({
        id: assistantId,
        text: result.text,
        status: result.status,
        actions: result.actions,
        sources: result.sources,
        retryText: result.retryText,
        requestId
      })
    } finally {
      this.SET_SENDING(false)
      this.persist()
    }
  }

  @Mutation
  private APPLY(patch: { id: string, text: string, status: 'ok' | 'loading' | 'error', actions: any[], sources: string[], retryText: string, requestId?: string }) {
    this.messages = this.messages.map(item => {
      if (item.id !== patch.id) {
        return item
      }
      return {
        id: item.id,
        role: item.role,
        text: patch.text != null ? patch.text : item.text,
        status: patch.status || item.status,
        actions: patch.actions || item.actions,
        sources: patch.sources || item.sources,
        retryText: patch.retryText != null ? patch.retryText : item.retryText,
        requestId: patch.requestId || item.requestId
      }
    })
  }

  @Mutation
  private persist() {
    const id = this.adminId || adminId()
    if (!id) {
      return
    }
    const messages = this.messages.filter(item => item.status !== 'loading').slice(-40)
    localStorage.setItem(sessionKey(id), JSON.stringify({
      sessionId: this.sessionId,
      messages
    }))
  }

  @Action
  public reset(id: string) {
    if (id) {
      localStorage.removeItem(sessionKey(id))
    }
    this.SET_MESSAGES([])
    this.SET_SESSION('')
    this.SET_WINDOW(false)
    this.SET_SENDING(false)
    this.RESET_READY()
  }
}

export const AiAssistantModule = getModule(AiAssistant)
