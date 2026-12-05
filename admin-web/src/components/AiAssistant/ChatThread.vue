<template>
  <div class="thread">
    <div ref="list" class="list">
      <div v-if="messages.length === 0" class="row bot">
        <span class="avatar" aria-hidden="true">
          <img :src="defaultFace" alt="" />
        </span>
        <div class="bubble">你好，我是苍穹外卖 AI 助手！<br>我可以帮你解答运营问题、分析数据、提供建议~</div>
      </div>
      <div v-for="item in messages" :key="item.id" :class="['row', item.role === 'user' ? 'me' : 'bot']">
        <span v-if="item.role !== 'user'" class="avatar" aria-hidden="true">
          <img :src="avatarOf(item)" alt="" />
        </span>
        <div class="bubble">
          <div class="text">{{ item.text }}</div>
          <div v-for="action in item.actions" :key="action.url" class="file">
            <span class="xls">X</span>
            <div class="file-name">
              <strong>{{ action.fileName }}</strong>
              <span>生成成功</span>
            </div>
            <button type="button" @click="$emit('download', action)">下载</button>
          </div>
          <button v-if="item.status === 'error'" type="button" class="retry" :disabled="sending || locked" @click="retry(item)">重试</button>
        </div>
      </div>
    </div>
    <div v-if="suggestions && suggestions.length" class="hints">
      <span>你可以这样问我：</span>
      <button v-for="item in suggestions" :key="item" type="button" :disabled="sending || locked" @click="ask(item)">{{ item }}</button>
    </div>
    <form class="composer" @submit.prevent="submit">
      <textarea
        v-model="draft"
        rows="2"
        placeholder="请输入问题"
        aria-label="请输入问题"
        @keydown.enter.exact.prevent="submit"
      />
      <button type="submit" :disabled="sending || locked" aria-label="发送">发送</button>
    </form>
  </div>
</template>

<script lang="ts">
import { Component, Prop, Vue, Watch } from 'vue-property-decorator'
import { ChatMessage } from '@/utils/aiAssistant'
import idleFace from '@/assets/ai/idle.png'
import answerFace from '@/assets/ai/answer.png'
import thinkFace from '@/assets/ai/think.png'

@Component({ name: 'ChatThread' })
export default class extends Vue {
  @Prop({ default: () => [] }) private messages!: ChatMessage[]
  @Prop({ default: false }) private sending!: boolean
  @Prop({ default: () => [] }) private suggestions!: string[]

  private draft = ''
  private locked = false
  private defaultFace = idleFace

  private avatarOf(item: ChatMessage) {
    if (item.status === 'loading') {
      return thinkFace
    }
    if (item.status === 'ok') {
      return answerFace
    }
    return idleFace
  }

  mounted() {
    this.pinToBottom()
  }

  @Watch('messages', { deep: true })
  private pinToBottom() {
    const pin = () => {
      const list = this.$refs.list as HTMLElement
      if (!list) {
        return
      }
      list.scrollTop = list.scrollHeight
      let node = list.parentElement
      while (node) {
        if (node.scrollHeight > node.clientHeight + 8) {
          node.scrollTop = node.scrollHeight
        }
        if (node.classList.contains('app-main')) {
          break
        }
        node = node.parentElement
      }
    }
    this.$nextTick(() => {
      pin()
      window.requestAnimationFrame(pin)
      window.setTimeout(pin, 80)
    })
  }

  @Watch('sending')
  private onSending(value: boolean) {
    if (!value) {
      this.locked = false
    }
  }

  private ask(text: string) {
    if (!text || this.sending || this.locked) {
      return
    }
    this.locked = true
    this.$emit('send', text)
  }

  private retry(item: ChatMessage) {
    if (this.sending || this.locked) {
      return
    }
    this.locked = true
    this.$emit('retry', item.id)
  }

  private submit() {
    const text = this.draft.trim()
    if (!text || this.sending || this.locked) {
      return
    }
    this.locked = true
    this.draft = ''
    this.$emit('send', text)
  }
}
</script>

<style lang="scss" scoped>
.thread { display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden; }
.list { flex: 1; min-height: 0; overflow-y: auto; padding: 16px; }
.row { display: flex; margin-bottom: 14px; }
.row.me { justify-content: flex-end; }
.avatar {
  width: 32px; height: 32px; margin-right: 8px; border-radius: 50%;
  background: #ffc200; display: inline-flex; align-items: center; justify-content: center; flex: none; overflow: hidden;
}
.avatar img { width: 100%; height: 100%; object-fit: cover; display: block; }
.bubble { max-width: 78%; background: #fff; border: 1px solid #eee; border-radius: 8px; padding: 10px 12px; color: #333; line-height: 1.6; }
.me .bubble { background: #fff6d8; }
.text { white-space: pre-wrap; }
.sources { margin-top: 6px; color: #8a8a8a; font-size: 12px; }
.file { margin-top: 8px; display: flex; align-items: center; gap: 8px; background: #f7f8fa; border-radius: 8px; padding: 8px; }
.xls { width: 32px; height: 32px; border-radius: 4px; background: #1f9d55; color: #fff; display: inline-flex; align-items: center; justify-content: center; font-weight: 700; }
.file-name { flex: 1; display: flex; flex-direction: column; font-size: 12px; color: #1f9d55; }
.file-name strong { color: #333; font-size: 13px; }
.file button, .retry, .hints button, .composer button {
  border: 0; background: #ffc200; color: #333; border-radius: 4px; padding: 6px 12px; cursor: pointer;
}
.retry { margin-top: 8px; }
.hints { padding: 0 16px 8px; color: #888; font-size: 12px; }
.hints button { margin: 6px 6px 0 0; background: #fff; border: 1px solid #eee; }
.composer { display: flex; gap: 8px; padding: 12px; border-top: 1px solid #f0f0f0; }
textarea { flex: 1; resize: none; border: 1px solid #eee; border-radius: 4px; padding: 8px; font: inherit; }
.composer button:disabled { opacity: 0.6; cursor: wait; }
</style>
