<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '../api/http'

type User = { id: string; username: string; displayName: string; enabled: boolean; failedAttempts: number; lockedUntil: string | null; locked: boolean; lastLoginAt: string | null; roles: string[] }
type Role = { id: string; code: string; name: string }
type Audit = { actor: string; action: string; result: string; occurredAt: string }
const rows = ref<User[]>([]), roles = ref<Role[]>([]), auditRows = ref<Audit[]>([])
const total = ref(0), loading = ref(false), error = ref(''), forbidden = ref(false)
const dialog = ref(false), auditDialog = ref(false), editing = ref<User | null>(null)
const filters = reactive({ keyword: '', page: 0, size: 20 })
const form = reactive({ username: '', displayName: '', password: '', roles: [] as string[] })

async function load() {
  loading.value = true; error.value = ''; forbidden.value = false
  try {
    const [users, roleList] = await Promise.all([http.get('/users', { params: filters }), http.get('/roles')])
    rows.value = users.data.content; total.value = users.data.total; roles.value = roleList.data
  } catch (e: any) {
    rows.value = []; total.value = 0
    if (e.response?.status === 403) forbidden.value = true
    else error.value = e.response?.data?.message || '用户列表加载失败'
  } finally { loading.value = false }
}
function openCreate() { editing.value = null; Object.assign(form, { username: '', displayName: '', password: '', roles: [] }); dialog.value = true }
function openEdit(user: User) { editing.value = user; Object.assign(form, { username: user.username, displayName: user.displayName, password: '', roles: [...user.roles] }); dialog.value = true }
async function save() {
  if (!form.displayName.trim() || (!editing.value && (!form.username.trim() || form.password.length < 12 || !form.roles.length))) return ElMessage.warning('请填写完整的用户资料、至少一个角色和不少于 12 位的初始密码')
  await ElMessageBox.confirm(editing.value ? '确认保存用户信息和角色变更？' : '确认创建用户并分配所选角色？', '确认操作', { type: 'warning' })
  if (editing.value) {
    const id = editing.value.id
    if (form.displayName.trim() !== editing.value.displayName) await http.put(`/users/${id}`, { displayName: form.displayName.trim() })
    if ([...form.roles].sort().join(',') !== [...editing.value.roles].sort().join(',')) await http.put(`/users/${id}/roles`, { roles: form.roles })
  } else {
    await http.post('/users', { username: form.username.trim(), displayName: form.displayName.trim(), password: form.password, roles: form.roles })
  }
  form.password = ''; dialog.value = false; ElMessage.success('用户信息已保存'); await load()
}
async function setEnabled(user: User) {
  await ElMessageBox.confirm(`确认${user.enabled ? '禁用' : '启用'}账户 ${user.username}？`, '确认账户状态', { type: 'warning' })
  await http.put(`/users/${user.id}/enabled`, { enabled: !user.enabled }); ElMessage.success('账户状态已更新'); await load()
}
async function unlock(user: User) {
  await ElMessageBox.confirm(`确认解除 ${user.username} 的锁定并清零失败次数？`, '确认解锁', { type: 'warning' })
  await http.post(`/users/${user.id}/unlock`); ElMessage.success('账户已解锁'); await load()
}
async function resetPassword(user: User) {
  const { value } = await ElMessageBox.prompt(`输入 ${user.username} 的新密码（至少 12 位）`, '重置密码', { inputType: 'password', inputValidator: v => v.length >= 12 || '密码至少 12 位' })
  await ElMessageBox.confirm('重置后旧 JWT 与旧密码将失效，确认继续？', '确认重置', { type: 'warning' })
  await http.post(`/users/${user.id}/password-reset`, { newPassword: value }); ElMessage.success('密码已重置')
}
async function showAudit(user: User) {
  auditRows.value = (await http.get<Audit[]>(`/users/${user.id}/audit`)).data; auditDialog.value = true
}
onMounted(load)
</script>

<template>
  <div>
    <div class="page-head"><div><h2>用户与角色管理</h2><p class="muted">仅系统管理员可维护用户；权限由现有角色决定，不在此编辑权限定义。</p></div><el-button type="primary" @click="openCreate">新增用户</el-button></div>
    <el-result v-if="forbidden" icon="warning" title="无权管理用户"/>
    <div v-else class="panel">
      <el-alert v-if="error" type="error" :title="error" :closable="false"><template #default><el-button size="small" @click="load">重试</el-button></template></el-alert>
      <div class="toolbar"><el-input v-model="filters.keyword" placeholder="用户名或显示名称" clearable style="width:240px" @keyup.enter="filters.page=0;load()"/><el-button @click="filters.page=0;load()">查询</el-button><el-button @click="load">刷新</el-button></div>
      <el-table v-loading="loading" :data="rows" empty-text="暂无用户">
        <el-table-column prop="username" label="用户名" min-width="150"/><el-table-column prop="displayName" label="显示名称" min-width="140"/><el-table-column label="角色" min-width="220"><template #default="scope">{{ scope.row.roles.join('、') || '未分配' }}</template></el-table-column>
        <el-table-column label="账户" width="95"><template #default="scope"><el-tag :type="scope.row.enabled ? 'success' : 'danger'">{{ scope.row.enabled ? '启用' : '禁用' }}</el-tag></template></el-table-column>
        <el-table-column label="锁定" width="130"><template #default="scope"><el-tag :type="scope.row.locked ? 'warning' : 'info'">{{ scope.row.locked ? '锁定中' : '未锁定' }}</el-tag></template></el-table-column>
        <el-table-column prop="failedAttempts" label="失败次数" width="90"/>
        <el-table-column label="操作" min-width="350"><template #default="scope"><el-button link @click="openEdit(scope.row)">编辑/角色</el-button><el-button link @click="setEnabled(scope.row)">{{ scope.row.enabled ? '禁用' : '启用' }}</el-button><el-button link @click="resetPassword(scope.row)">重置密码</el-button><el-button v-if="scope.row.locked || scope.row.failedAttempts" link @click="unlock(scope.row)">解锁</el-button><el-button link @click="showAudit(scope.row)">安全审计</el-button></template></el-table-column>
      </el-table>
      <el-pagination class="pager" :current-page="filters.page+1" :page-size="filters.size" :total="total" @current-change="(page: number) => { filters.page=page-1; load() }"/>
    </div>
    <el-dialog v-model="dialog" :title="editing ? '编辑用户' : '新增用户'" width="520px"><el-form label-width="100px"><el-form-item label="用户名"><el-input v-model="form.username" :disabled="!!editing" maxlength="80"/></el-form-item><el-form-item label="显示名称"><el-input v-model="form.displayName" maxlength="120"/></el-form-item><el-form-item v-if="!editing" label="初始密码"><el-input v-model="form.password" type="password" show-password autocomplete="new-password"/></el-form-item><el-form-item label="角色"><el-select v-model="form.roles" multiple placeholder="选择现有角色" style="width:100%"><el-option v-for="role in roles" :key="role.id" :label="`${role.name} (${role.code})`" :value="role.code"/></el-select></el-form-item></el-form><template #footer><el-button @click="dialog=false">取消</el-button><el-button type="primary" @click="save">保存</el-button></template></el-dialog>
    <el-dialog v-model="auditDialog" title="账户安全审计" width="650px"><el-table :data="auditRows" empty-text="暂无安全审计记录"><el-table-column prop="occurredAt" label="时间" min-width="190"/><el-table-column prop="actor" label="操作人" min-width="130"/><el-table-column prop="action" label="操作" min-width="140"/><el-table-column prop="result" label="结果" width="90"/></el-table></el-dialog>
  </div>
</template>

<style scoped>.pager{margin-top:16px;justify-content:flex-end}.toolbar{margin-bottom:16px}.muted{color:#64748b}</style>
