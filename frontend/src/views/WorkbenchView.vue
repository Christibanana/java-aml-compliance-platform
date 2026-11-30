<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { http } from '../api/http'
import { useAuthStore } from '../stores/auth'

type Queue = 'MY_ALERTS' | 'UNASSIGNED_ALERTS' | 'MY_CASES' | 'PENDING_REVIEW_CASES' | 'HANDLED_TODAY'
type Task = { id: string; type: 'ALERT' | 'CASE'; reference: string; title: string; status: string; riskLevel: string; ownerUsername: string | null; createdAt: string }
type Counts = { myAlerts: number; unassignedAlerts: number; myCases: number; pendingReviewCases: number; handledToday: number }
const auth = useAuthStore()
const router = useRouter()
const canAlert = computed(() => auth.has('ALERT_REVIEW'))
const canCase = computed(() => auth.has('CASE_INVESTIGATE'))
const counts = ref<Counts | null>(null)
const rows = ref<Task[]>([])
const total = ref(0)
const loading = ref(false)
const error = ref('')
const forbidden = ref(false)
const filters = reactive({ queue: (canAlert.value ? 'MY_ALERTS' : 'MY_CASES') as Queue, status: '', riskLevel: '', owner: 'ALL', sort: 'NEWEST', page: 0, size: 20 })
const cards = computed(() => [
  { queue: 'MY_ALERTS' as Queue, title: '我的待处理预警', value: counts.value?.myAlerts ?? 0, enabled: canAlert.value },
  { queue: 'UNASSIGNED_ALERTS' as Queue, title: '未分派预警', value: counts.value?.unassignedAlerts ?? 0, enabled: canAlert.value },
  { queue: 'MY_CASES' as Queue, title: '我的调查案件', value: counts.value?.myCases ?? 0, enabled: canCase.value },
  { queue: 'PENDING_REVIEW_CASES' as Queue, title: '待复核案件', value: counts.value?.pendingReviewCases ?? 0, enabled: canCase.value },
  { queue: 'HANDLED_TODAY' as Queue, title: '今日已处理', value: counts.value?.handledToday ?? 0, enabled: canAlert.value || canCase.value }
].filter(card => card.enabled))
const statuses = computed(() => filters.queue.includes('ALERT') ? ['NEW', 'ASSIGNED', 'IN_REVIEW', 'CLOSED', 'ESCALATED'] : filters.queue.includes('CASE') ? ['OPEN', 'INVESTIGATING', 'PENDING_REVIEW', 'CLOSED'] : ['NEW', 'ASSIGNED', 'IN_REVIEW', 'ESCALATED', 'OPEN', 'INVESTIGATING', 'PENDING_REVIEW', 'CLOSED'])

async function load() {
  loading.value = true; error.value = ''; forbidden.value = false
  try {
    const [summary, page] = await Promise.all([
      http.get<Counts>('/workbench'),
      http.get('/workbench/tasks', { params: filters })
    ])
    counts.value = summary.data
    rows.value = page.data.content
    total.value = page.data.total
  } catch (e: any) {
    rows.value = []; total.value = 0
    if (e.response?.status === 403) forbidden.value = true
    else error.value = e.response?.data?.message || '工作台加载失败'
  } finally { loading.value = false }
}
function selectQueue(queue: Queue) { filters.queue = queue; filters.status = ''; filters.owner = 'ALL'; filters.page = 0; load() }
function search() { filters.page = 0; load() }
function pageChange(page: number) { filters.page = page - 1; load() }
function openTask(task: Task) { router.push({ path: task.type === 'ALERT' ? '/alerts' : '/cases', query: { id: task.id } }) }
onMounted(load)
</script>

<template>
  <div>
    <div class="page-head"><div><h2>预警与案件工作台</h2><p class="muted">个人任务由后端按当前登录人查询；今日按北京时间统计处理历史。</p></div><el-button @click="load">刷新</el-button></div>
    <el-result v-if="forbidden" icon="warning" title="无权访问工作台" sub-title="需要预警审核或案件调查权限"/>
    <el-alert v-else-if="error" type="error" :title="error" :closable="false"><template #default><el-button size="small" @click="load">重试</el-button></template></el-alert>
    <div v-else v-loading="loading">
      <div class="queue-cards"><el-card v-for="card in cards" :key="card.queue" class="queue-card" :class="{ selected: filters.queue === card.queue }" shadow="hover" role="button" tabindex="0" @click="selectQueue(card.queue)" @keydown.enter="selectQueue(card.queue)"><span>{{ card.title }}</span><strong>{{ card.value }}</strong></el-card></div>
      <div class="panel">
        <div class="toolbar filters">
          <el-select v-model="filters.status" placeholder="处理状态" clearable style="width:150px" @change="search"><el-option v-for="status in statuses" :key="status" :label="status" :value="status"/></el-select>
          <el-select v-model="filters.riskLevel" placeholder="风险等级" clearable style="width:140px" @change="search"><el-option v-for="level in ['HIGH','MEDIUM','LOW']" :key="level" :label="level" :value="level"/></el-select>
          <el-select v-model="filters.owner" style="width:150px" @change="search"><el-option label="全部负责人" value="ALL"/><el-option label="由我负责" value="ME"/><el-option label="未分派" value="UNASSIGNED"/></el-select>
          <el-select v-model="filters.sort" style="width:150px" @change="search"><el-option label="创建时间：最新" value="NEWEST"/><el-option label="创建时间：最早" value="OLDEST"/></el-select>
        </div>
        <el-table :data="rows" empty-text="当前筛选下没有任务" @row-click="openTask">
          <el-table-column prop="type" label="类型" width="90"/><el-table-column prop="reference" label="编号" min-width="210"/><el-table-column prop="title" label="摘要 / 标题" min-width="220" show-overflow-tooltip/>
          <el-table-column prop="riskLevel" label="风险" width="90"/><el-table-column prop="status" label="状态" width="140"/><el-table-column label="负责人" width="130"><template #default="scope">{{ scope.row.ownerUsername || '未知 / 未分派' }}</template></el-table-column>
          <el-table-column label="创建时间" min-width="180"><template #default="scope">{{ new Date(scope.row.createdAt).toLocaleString() }}</template></el-table-column>
          <el-table-column label="操作" width="100"><template #default="scope"><el-button link type="primary" @click.stop="openTask(scope.row)">查看处理</el-button></template></el-table-column>
        </el-table>
        <el-pagination class="pager" :current-page="filters.page + 1" :page-size="filters.size" :total="total" @current-change="pageChange"/>
      </div>
    </div>
  </div>
</template>

<style scoped>.queue-cards{display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:12px;margin-bottom:16px}.queue-card{cursor:pointer}.queue-card span{display:block;color:#64748b}.queue-card strong{font-size:28px}.queue-card.selected{border-color:#1f6feb;background:#eef5ff}.filters{display:flex;flex-wrap:wrap;gap:10px;margin-bottom:16px}.pager{margin-top:16px;justify-content:flex-end}</style>
