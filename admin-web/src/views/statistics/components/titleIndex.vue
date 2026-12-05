<template>
  <div class="title-index">
    <div class="month">
      <ul class="tabs">
        <li
          class="li-tab"
          v-for="(item, index) in tabsParam"
          @click="toggleTabs(index)"
          :class="{ active: index === nowIndex }"
          :key="index"
        >
          {{ item }}
          <span></span>
        </li>
      </ul>
    </div>
    <div class="get-time">
      <p>
        已选时间：{{ tateData[0] }} 至
        {{ tateData[tateData.length - 1] }}
      </p>
    </div>
    <el-button
      icon="iconfont icon-download"
      class="right-el-button"
      @click="handleExport"
      >数据导出</el-button
    >
  </div>
</template>

<script lang="ts">
import { Component, Vue, Prop, Watch } from 'vue-property-decorator'
import { exportInfor } from '@/api/index'
@Component({
  name: 'TitleIndex',
})
export default class extends Vue {
  @Prop() private flag!: any
  @Prop() private tateData!: any
  @Prop() private turnoverData!: any

  nowIndex = 2 - 1
  value = []
  tabsParam = ['昨日', '近7日', '近30日', '本周', '本月']
  @Watch('flag')
  getNowIndex(val) {
    this.nowIndex = val
  }
  // tab切换
  toggleTabs(index: number) {
    this.nowIndex = index
    this.value = []
    this.$emit('sendTitleInd', index + 1)
  }
  //  数据导出
  /** 导出按钮操作 */
  handleExport() {
    const dates = this.tateData || []
    const begin = dates.length ? dates[0] : ''
    const end = dates.length ? dates[dates.length - 1] : ''
    const label = begin && end ? begin + ' 至 ' + end : '当前所选时间'
    this.$confirm('是否确认导出 ' + label + ' 的运营数据?', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning',
    })
      .then(() => {
        const query = begin && end ? { begin: begin, end: end } : undefined
        return exportInfor(query)
      })
      .then((response) => {
        if (!response || !response.data) {
          return
        }
        const url = window.URL.createObjectURL(response.data)
        const link = document.createElement('a')
        document.body.appendChild(link)
        link.href = url
        link.download = begin && end ? '运营数据_' + begin + '_' + end + '.xlsx' : '运营数据统计报表.xlsx'
        link.click()
        window.URL.revokeObjectURL(url)
      })
      .catch(() => undefined)
  }
}
</script>
