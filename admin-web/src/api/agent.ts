import axios from 'axios'
import { getToken } from '@/utils/cookies'

const client = axios.create({
  baseURL: process.env.NODE_ENV === 'development' ? '' : (process.env.VUE_APP_AGENT_API || 'http://127.0.0.1:8090'),
  timeout: 90000
})

function requestId() {
  return 'r' + Date.now().toString(16) + Math.random().toString(16).slice(2)
}

export function askAdmin(message: string, sessionId: string, requestIdValue?: string) {
  return client.post('/agent/admin/chat', {
    message,
    sessionId
  }, {
    headers: {
      token: getToken() || '',
      'X-Request-Id': requestIdValue || requestId()
    }
  })
}

export function downloadAdminFile(url: string) {
  return client.get(url, {
    responseType: 'blob',
    headers: {
      token: getToken() || ''
    }
  })
}

export function chatErrorMessage(error: any): string {
  const status = error && error.response ? error.response.status : 0
  if (status === 401 || status === 403) {
    return '登录已失效，请重新登录'
  }
  const data = error && error.response ? error.response.data : null
  if (data && data.msg) {
    return data.msg
  }
  if (!error || !error.response) {
    return '连不上助手服务。请确认 sky-agent 已在 8090 端口启动后重试'
  }
  return '网络异常，请重试'
}
