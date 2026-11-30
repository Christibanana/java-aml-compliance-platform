<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '../api/http'
import { useAuthStore } from '../stores/auth'

type Profile = { username: string; displayName: string; enabled: boolean; locked: boolean; roles: string[]; lastLoginAt: string | null }
const auth = useAuthStore()
const profile = ref<Profile | null>(null), loading = ref(false), error = ref('')
const form = reactive({ currentPassword: '', newPassword: '', confirmPassword: '' })
async function load() { loading.value = true; error.value = ''; try { profile.value = (await http.get<Profile>('/users/me')).data } catch { error.value = '账号信息加载失败' } finally { loading.value = false } }
async function changePassword() {
  if (!form.currentPassword || form.newPassword.length < 12 || form.newPassword !== form.confirmPassword) return ElMessage.warning('请确认当前密码、新密码至少 12 位且两次输入一致')
  await ElMessageBox.confirm('修改密码后当前令牌失效，需要重新登录。确认继续？', '确认修改', { type: 'warning' })
  await http.post('/users/me/password', { currentPassword: form.currentPassword, newPassword: form.newPassword })
  form.currentPassword = ''; form.newPassword = ''; form.confirmPassword = ''
  ElMessage.success('密码已修改，请重新登录'); auth.logout()
}
onMounted(load)
</script>

<template><div><div class="page-head"><h2>我的账号</h2><el-button @click="load">刷新</el-button></div><el-alert v-if="error" type="error" :title="error" :closable="false"/><div v-loading="loading" class="panel"><el-descriptions v-if="profile" :column="2" border><el-descriptions-item label="用户名">{{ profile.username }}</el-descriptions-item><el-descriptions-item label="显示名称">{{ profile.displayName }}</el-descriptions-item><el-descriptions-item label="角色">{{ profile.roles.join('、') }}</el-descriptions-item><el-descriptions-item label="账户状态">{{ profile.enabled ? '启用' : '禁用' }}</el-descriptions-item><el-descriptions-item label="最近登录">{{ profile.lastLoginAt || '未知' }}</el-descriptions-item></el-descriptions><el-empty v-else-if="!loading" description="暂无账号信息"/><h3>修改密码</h3><el-form label-position="top" class="password-form"><el-form-item label="当前密码"><el-input v-model="form.currentPassword" type="password" autocomplete="current-password"/></el-form-item><el-form-item label="新密码（至少 12 位）"><el-input v-model="form.newPassword" type="password" autocomplete="new-password"/></el-form-item><el-form-item label="确认新密码"><el-input v-model="form.confirmPassword" type="password" autocomplete="new-password"/></el-form-item><el-button type="primary" @click="changePassword">修改密码</el-button></el-form></div></div></template>

<style scoped>.password-form{max-width:420px}.panel{padding:24px}h3{margin-top:28px}</style>
