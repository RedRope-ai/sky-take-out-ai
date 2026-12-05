<template>
  <div class="ai-layer">
    <section
      v-if="open"
      class="window"
      :class="{ narrow: narrow }"
      :style="windowStyle"
      role="dialog"
      aria-label="苍穹 AI 助手"
    >
      <header @pointerdown="startWindowDrag">
        <strong>苍穹 AI 助手</strong>
        <span class="online">在线</span>
        <button type="button" aria-label="最小化" title="最小化" @pointerdown.stop @click="close">—</button>
        <button type="button" aria-label="关闭" title="关闭" @pointerdown.stop @click="close">×</button>
      </header>
      <chat-thread
        :messages="messages"
        :sending="sending"
        :suggestions="suggestions"
        @send="send"
        @retry="retry"
        @download="download"
      />
    </section>
    <button
      v-if="enabled"
      class="ball"
      :style="ballStyle"
      type="button"
      aria-label="打开 AI 助手"
      title="AI 助手"
      @pointerdown="startBallDrag"
    >
      <span class="hide" aria-label="隐藏悬浮助手" title="隐藏" @pointerdown.stop @click.stop="hide">×</span>
      <img :src="faceSrc" alt="" />
    </button>
  </div>
</template>

<script lang="ts">
import { Component, Vue } from 'vue-property-decorator'
import { Message } from 'element-ui'
import ChatThread from './ChatThread.vue'
import { AiAssistantModule } from '@/store/modules/aiAssistant'
import { downloadAdminFile } from '@/api/agent'
import { ChatAction, FLOATING_KEY, clamp, fileNameFrom, readBlobText, snapToEdge } from '@/utils/aiAssistant'
import idleFace from '@/assets/ai/idle.png'
import answerFace from '@/assets/ai/answer.png'
import thinkFace from '@/assets/ai/think.png'

@Component({
  name: 'GlobalAiAssistant',
  components: { ChatThread }
})
export default class extends Vue {
  private ballX = 0
  private ballY = 0
  private winX = 0
  private winY = 0
  private narrow = false
  private suggestions = ['今日营业额是多少？', '近7天订单趋势', '导出近7天运营数据']

  get enabled() { return AiAssistantModule.floatingEnabled }
  get open() { return AiAssistantModule.windowOpen }
  get messages() { return AiAssistantModule.messages }
  get sending() { return AiAssistantModule.sending }

  get faceSrc() {
    if (this.sending) {
      return thinkFace
    }
    const list = this.messages
    if (list && list.length) {
      const last = list[list.length - 1]
      if (last.role === 'assistant' && last.status === 'ok') {
        return answerFace
      }
    }
    return idleFace
  }

  get ballStyle() {
    return { left: this.ballX + 'px', top: this.ballY + 'px' }
  }

  get windowStyle() {
    if (this.narrow) {
      return {}
    }
    return { left: this.winX + 'px', top: this.winY + 'px' }
  }

  mounted() {
    AiAssistantModule.bootstrap()
    this.layout()
    window.addEventListener('resize', this.layout)
    window.addEventListener('storage', this.onStorage)
  }

  beforeDestroy() {
    window.removeEventListener('resize', this.layout)
    window.removeEventListener('storage', this.onStorage)
  }

  private onStorage(event: StorageEvent) {
    if (event.key === FLOATING_KEY) {
      AiAssistantModule.applyFloating(event.newValue)
    }
  }

  private layout() {
    const width = window.innerWidth
    const height = window.innerHeight
    this.narrow = width < 1024
    this.ballX = snapToEdge(this.ballX || width - 88, 64, width, 16)
    this.ballY = clamp(this.ballY || height - 88, 16, height - 80)
    this.winX = clamp(this.winX || width - 444, 8, Math.max(8, width - 428))
    this.winY = clamp(this.winY || height - 700, 8, Math.max(8, height - 120))
  }

  private startBallDrag(event: PointerEvent) {
    this.track(event, this.ballX, this.ballY, (x, y) => {
      this.ballX = clamp(x, 8, window.innerWidth - 72)
      this.ballY = clamp(y, 8, window.innerHeight - 72)
    }, (moved) => {
      if (!moved) {
        AiAssistantModule.toggleWindow()
        return
      }
      this.ballX = snapToEdge(this.ballX, 64, window.innerWidth, 16)
    })
  }

  private startWindowDrag(event: PointerEvent) {
    if (this.narrow) {
      return
    }
    this.track(event, this.winX, this.winY, (x, y) => {
      this.winX = clamp(x, 8, window.innerWidth - 428)
      this.winY = clamp(y, 8, window.innerHeight - 120)
    }, () => undefined)
  }

  private track(event: PointerEvent, originX: number, originY: number, moveTo: (x: number, y: number) => void, done: (moved: boolean) => void) {
    const startX = event.clientX
    const startY = event.clientY
    let moved = false
    const move = (e: PointerEvent) => {
      const dx = e.clientX - startX
      const dy = e.clientY - startY
      if (Math.abs(dx) + Math.abs(dy) > 4) {
        moved = true
      }
      moveTo(originX + dx, originY + dy)
    }
    const up = () => {
      window.removeEventListener('pointermove', move)
      window.removeEventListener('pointerup', up)
      done(moved)
    }
    window.addEventListener('pointermove', move)
    window.addEventListener('pointerup', up)
  }

  private hide() {
    AiAssistantModule.setFloating(false)
  }

  private close() {
    AiAssistantModule.closeWindow()
  }

  private send(text: string) {
    AiAssistantModule.send(text)
  }

  private retry(id: string) {
    AiAssistantModule.retry(id)
  }

  private async download(action: ChatAction) {
    try {
      const response = await downloadAdminFile(action.url)
      const blob: Blob = response.data
      if (blob.type && blob.type.indexOf('json') >= 0) {
        const text = await readBlobText(blob)
        const body = JSON.parse(text)
        Message.error((body && body.msg) || '文件不存在或已过期')
        return
      }
      const name = fileNameFrom(response.headers['content-disposition'], action.fileName)
      const url = window.URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = name
      link.click()
      window.URL.revokeObjectURL(url)
    } catch (error) {
      Message.error('文件不存在或已过期')
    }
  }
}
</script>

<style lang="scss" scoped>
.ai-layer { position: fixed; left: 0; top: 0; width: 0; height: 0; overflow: visible; z-index: 1600; pointer-events: none; }
.window, .ball { pointer-events: auto; position: fixed; }
.window {
  width: 420px; height: 620px; background: #fff; border-radius: 8px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12); display: flex; flex-direction: column; overflow: hidden;
}
.window.narrow { left: 0 !important; top: 0 !important; width: 100%; height: 100%; border-radius: 0; }
header {
  height: 48px; background: #ffc200; display: flex; align-items: center; gap: 8px; padding: 0 12px; cursor: move;
}
header strong { flex: 1; }
.online::before { content: ''; display: inline-block; width: 8px; height: 8px; margin-right: 4px; border-radius: 50%; background: #1f9d55; }
header button { border: 0; background: transparent; width: 28px; height: 28px; cursor: pointer; font-size: 18px; }
.ball {
  width: 64px; height: 64px; padding: 0; border: 0; border-radius: 50%; background: #ffc200;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.16); cursor: pointer; overflow: hidden;
}
.ball img { width: 100%; height: 100%; object-fit: cover; display: block; pointer-events: none; }
.hide {
  display: none; position: absolute; top: -6px; right: -6px; width: 18px; height: 18px; border-radius: 50%;
  background: #333; color: #fff; font-size: 12px; line-height: 18px;
}
.ball:hover .hide { display: block; }
</style>
