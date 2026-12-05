<template>
  <div class="ai-page">
    <aside>
      <button type="button" @click="create">新建会话</button>
      <p>会话保存在本机，只对当前登录的管理员可见。关闭悬浮球不会清空记录。</p>
    </aside>
    <section class="panel">
      <header>
        <h2>AI助手</h2>
        <el-switch v-model="floating" active-text="显示悬浮助手" />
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
  </div>
</template>

<script lang="ts">
import { Component, Vue } from 'vue-property-decorator'
import { Message } from 'element-ui'
import ChatThread from '@/components/AiAssistant/ChatThread.vue'
import { AiAssistantModule } from '@/store/modules/aiAssistant'
import { downloadAdminFile } from '@/api/agent'
import { ChatAction, fileNameFrom, readBlobText } from '@/utils/aiAssistant'

@Component({
  name: 'AiAssistantPage',
  components: { ChatThread }
})
export default class extends Vue {
  private suggestions = ['今日订单多少？', '热门菜品有哪些？', '营业额趋势分析', '用户增长情况', '菜品销量排行', '导出本月运营数据']

  get messages() { return AiAssistantModule.messages }
  get sending() { return AiAssistantModule.sending }
  get floating() { return AiAssistantModule.floatingEnabled }
  set floating(value: boolean) { AiAssistantModule.setFloating(value) }

  created() {
    AiAssistantModule.bootstrap()
  }

  private create() {
    AiAssistantModule.newSession()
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
      const link = document.createElement('a')
      link.href = window.URL.createObjectURL(blob)
      link.download = fileNameFrom(response.headers['content-disposition'], action.fileName)
      link.click()
      window.URL.revokeObjectURL(link.href)
    } catch (error) {
      Message.error('文件不存在或已过期')
    }
  }
}
</script>

<style lang="scss" scoped>
.ai-page { display: flex; height: 100%; min-height: 0; padding: 16px; gap: 16px; box-sizing: border-box; overflow: hidden; }
aside { width: 180px; background: #fff; border-radius: 8px; padding: 16px; flex: none; }
aside button { width: 100%; border: 0; background: #ffc200; border-radius: 4px; padding: 8px 0; cursor: pointer; }
aside p { color: #888; font-size: 12px; line-height: 1.6; }
.panel { flex: 1; background: #fff; border-radius: 8px; display: flex; flex-direction: column; min-width: 0; min-height: 0; overflow: hidden; }
header { display: flex; align-items: center; justify-content: space-between; padding: 12px 16px; border-bottom: 1px solid #f0f0f0; }
h2 { margin: 0; font-size: 18px; font-weight: 600; }
</style>
