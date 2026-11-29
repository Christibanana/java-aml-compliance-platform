<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { http } from '../api/http';
import { useAuthStore } from '../stores/auth';

interface Customer {
  id: string; customerNo: string; customerType: string; fullName: string; idType?: string;
  idNumberMasked?: string; countryCode?: string; riskLevel: string; status: string;
}

const router = useRouter();
const auth = useAuthStore();
interface KycRecord { status: string; documentSummary: string; submittedAt: string; version: number; reviewedAt?: string;
  reviewedBy?: string; reviewReason?: string; expiresAt?: string }
interface KycEvent { fromStatus?: string; toStatus: string; reason?: string; occurredAt: string; operatorId?: string; dataVersion?: number }
interface KycDetail { current: KycRecord | null; history: KycEvent[] }
interface PendingKyc { customerId: string; customerNo: string; fullName: string; submittedAt: string }
interface ScreeningSummary { id: string; queryName: string; provider: string; dataMode: string;
  status: string; matchCount: number; createdAt: string }
interface RiskScore { score: number; riskLevel: string; modelVersion: string; sourceDataMode: string; explanation: string }
const screeningRows = ref<ScreeningSummary[]>([]);
const riskHistory = ref<RiskScore[]>([]);
const pendingRows = ref<PendingKyc[]>([]);
const pendingLoading = ref(false);
const pendingVisible = ref(false);
const kycVisible = ref(false);
const kycLoading = ref(false);
const kycSaving = ref(false);
const kycCustomer = ref<Customer>();
const kyc = ref<KycDetail>();
const kycSummary = ref('');
const reviewReason = ref('');
const reviewExpiry = ref<Date>();
const rows = ref<Customer[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const editingId = ref<string>();
const keyword = ref('');
const formRef = ref<FormInstance>();
const form = reactive({ customerNo: '', customerType: 'INDIVIDUAL', fullName: '', idType: '',
  idNumberMasked: '', countryCode: 'CN', riskLevel: 'LOW', status: 'ACTIVE' });
const rules: FormRules = {
  customerNo: [{ required: true, message: '请输入客户编号' }, { pattern: /^[A-Za-z0-9_-]+$/, message: '仅支持字母、数字、下划线和连字符' }],
  fullName: [{ required: true, message: '请输入客户名称' }],
  countryCode: [{ pattern: /^[A-Za-z]{2}$/, message: '请输入两位国家/地区代码' }]
};

async function load() {
  loading.value = true;
  try { rows.value = (await http.get('/customers', { params: { keyword: keyword.value, size: 100 } })).data.content; }
  finally { loading.value = false; }
}
function openCreate() {
  editingId.value = undefined;
  Object.assign(form, { customerNo: '', customerType: 'INDIVIDUAL', fullName: '', idType: '',
    idNumberMasked: '', countryCode: 'CN', riskLevel: 'LOW', status: 'ACTIVE' });
  dialogVisible.value = true;
}
function openEdit(customer: Customer) {
  editingId.value = customer.id;
  Object.assign(form, customer);
  dialogVisible.value = true;
}
async function save() {
  if (!await formRef.value?.validate().catch(() => false)) return;
  saving.value = true;
  try {
    const payload = { ...form, countryCode: form.countryCode.toUpperCase() };
    if (editingId.value) await http.put(`/customers/${editingId.value}`, payload);
    else await http.post('/customers', payload);
    ElMessage.success(editingId.value ? '客户更新成功' : '客户创建成功');
    dialogVisible.value = false;
    await load();
  } finally { saving.value = false; }
}
onMounted(load);
async function openKyc(customer: Customer) {
  kycCustomer.value = customer;
  kycSummary.value = '';
  reviewReason.value = '';
  reviewExpiry.value = new Date(Date.now() + 365 * 24 * 60 * 60 * 1000);
  await loadKyc();
  kycVisible.value = true;
}
async function loadKyc() {
  if (!kycCustomer.value) return;
  kycLoading.value = true;
  try {
    kyc.value = (await http.get<KycDetail>(`/customers/${kycCustomer.value.id}/kyc`)).data;
    kycSummary.value = kyc.value.current?.documentSummary || '';
    screeningRows.value = auth.has('SCREENING_EXECUTE')
      ? (await http.get<ScreeningSummary[]>('/screenings', { params: { customerId: kycCustomer.value.id } })).data : [];
    riskHistory.value = auth.has('REPORT_READ')
      ? (await http.get<RiskScore[]>(`/risk-scores/customers/${kycCustomer.value.id}/history`)).data : [];
  }
  finally { kycLoading.value = false; }
}
async function loadPending() {
  pendingLoading.value = true;
  pendingVisible.value = true;
  try { pendingRows.value = (await http.get<PendingKyc[]>('/kyc/pending')).data; }
  finally { pendingLoading.value = false; }
}
async function openPending(row: PendingKyc) {
  await openKyc({ id: row.customerId, customerNo: row.customerNo, fullName: row.fullName,
    customerType: '', riskLevel: '', status: '' });
}
async function saveDraft() {
  if (!kycCustomer.value) return;
  kycSaving.value = true;
  try {
    kyc.value = (await http.put<KycDetail>(`/customers/${kycCustomer.value.id}/kyc`,
      { documentSummary: kycSummary.value, version: kyc.value?.current?.status === 'DRAFT' ? kyc.value.current.version : null })).data;
    ElMessage.success('KYC 草稿已保存');
  } finally { kycSaving.value = false; }
}
async function reassessKyc() {
  if (!kycCustomer.value) return;
  kycSaving.value = true;
  try {
    kyc.value = (await http.post<KycDetail>(`/customers/${kycCustomer.value.id}/kyc/reassessment`)).data;
    kycSummary.value = kyc.value.current?.documentSummary || '';
    ElMessage.success('已发起后续复核，请更新摘要后提交审核');
  } finally { kycSaving.value = false; }
}
async function submitKyc() {
  if (!kycCustomer.value || !kycSummary.value.trim()) { ElMessage.warning('请填写脱敏资料摘要'); return; }
  kycSaving.value = true;
  try {
    kyc.value = (await http.post<KycDetail>(`/customers/${kycCustomer.value.id}/kyc/submit`,
      { documentSummary: kycSummary.value.trim() })).data;
    kycSummary.value = '';
    ElMessage.success('KYC 已提交审核');
    if (auth.has('KYC_REVIEW')) await loadPending();
  } finally { kycSaving.value = false; }
}
async function reviewKyc(decision: 'VERIFIED' | 'REJECTED') {
  if (!kycCustomer.value || !reviewReason.value.trim()) { ElMessage.warning('请填写审核理由'); return; }
  if (decision === 'VERIFIED' && (!reviewExpiry.value || reviewExpiry.value.getTime() <= Date.now())) {
    ElMessage.warning('请选择未来的到期时间'); return;
  }
  kycSaving.value = true;
  try {
    kyc.value = (await http.post<KycDetail>(`/customers/${kycCustomer.value.id}/kyc/review`,
      { decision, reason: reviewReason.value.trim(), expiresAt: decision === 'VERIFIED' ? reviewExpiry.value!.toISOString() : null })).data;
    reviewReason.value = '';
    reviewExpiry.value = undefined;
    ElMessage.success(decision === 'VERIFIED' ? 'KYC 审核通过' : 'KYC 已退回');
    await loadPending();
  } finally { kycSaving.value = false; }
}
</script>

<template>
  <div>
    <div class="page-head"><div><h2>客户管理</h2><p class="muted">先创建客户，再进入其账户与交易。</p></div><el-button type="primary" @click="openCreate">新增客户</el-button></div>
    <div class="panel">
      <div class="toolbar"><el-input v-model="keyword" clearable placeholder="客户编号或名称" style="max-width:320px" @keyup.enter="load"/><el-button @click="load">查询</el-button><el-button v-if="auth.has('KYC_REVIEW')" :loading="pendingLoading" @click="loadPending">查看待审核客户</el-button></div>
      <el-table v-if="pendingVisible" v-loading="pendingLoading" :data="pendingRows" size="small" style="margin-bottom:16px" empty-text="暂无待审核客户">
        <el-table-column prop="customerNo" label="待审客户编号"/><el-table-column prop="fullName" label="客户名称"/>
        <el-table-column label="提交时间"><template #default="{row}">{{ new Date(row.submittedAt).toLocaleString() }}</template></el-table-column>
        <el-table-column label="操作"><template #default="{row}"><el-button link type="primary" @click="openPending(row)">审核</el-button></template></el-table-column>
      </el-table>
      <el-table v-loading="loading" :data="rows" empty-text="暂无客户">
        <el-table-column prop="customerNo" label="客户编号" min-width="140"/><el-table-column prop="fullName" label="名称" min-width="180"/>
        <el-table-column prop="customerType" label="类型" width="130"/><el-table-column prop="countryCode" label="国家/地区" width="100"/>
        <el-table-column prop="riskLevel" label="风险等级" width="100"/><el-table-column prop="status" label="状态" width="100"/>
        <el-table-column label="操作" width="260" fixed="right"><template #default="{row}"><el-button link type="primary" @click="openEdit(row)">编辑</el-button><el-button link type="primary" @click="openKyc(row)">KYC</el-button><el-button link type="primary" @click="router.push({path:'/accounts',query:{customerId:row.id,customerName:row.fullName}})">查看账户</el-button></template></el-table-column>
      </el-table>
    </div>
    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑客户' : '新增客户'" width="560px">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-row :gutter="16"><el-col :span="12"><el-form-item label="客户编号" prop="customerNo"><el-input v-model="form.customerNo" :disabled="!!editingId" maxlength="40"/></el-form-item></el-col><el-col :span="12"><el-form-item label="类型"><el-select v-model="form.customerType" :disabled="!!editingId" style="width:100%"><el-option label="个人" value="INDIVIDUAL"/><el-option label="机构" value="ORGANIZATION"/></el-select></el-form-item></el-col></el-row>
        <el-form-item label="客户名称" prop="fullName"><el-input v-model="form.fullName" maxlength="200"/></el-form-item>
        <el-row :gutter="16"><el-col :span="12"><el-form-item label="证件类型"><el-input v-model="form.idType" maxlength="30"/></el-form-item></el-col><el-col :span="12"><el-form-item label="脱敏证件号"><el-input v-model="form.idNumberMasked" maxlength="100" placeholder="仅填写脱敏值"/></el-form-item></el-col></el-row>
        <el-row :gutter="16"><el-col :span="8"><el-form-item label="国家/地区" prop="countryCode"><el-input v-model="form.countryCode" maxlength="2"/></el-form-item></el-col><el-col :span="8"><el-form-item label="风险等级"><el-select v-model="form.riskLevel" style="width:100%"><el-option v-for="item in ['LOW','MEDIUM','HIGH']" :key="item" :value="item"/></el-select></el-form-item></el-col><el-col :span="8"><el-form-item label="状态"><el-select v-model="form.status" :disabled="!editingId" style="width:100%"><el-option label="启用" value="ACTIVE"/><el-option label="停用" value="INACTIVE"/></el-select></el-form-item></el-col></el-row>
      </el-form>
      <template #footer><el-button @click="dialogVisible=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
    <el-dialog v-model="kycVisible" :title="`客户 KYC · ${kycCustomer?.fullName || ''}`" width="min(720px, 94vw)" top="3vh" style="max-height:94vh;overflow-y:auto">
      <div v-loading="kycLoading">
        <el-alert title="仅用于合成数据演示，请勿填写真实证件号码或上传真实身份材料" type="warning" :closable="false" show-icon />
        <p>当前状态：<strong>{{ kyc?.current?.status || '尚未提交' }}</strong></p>
        <p>客户风险等级：<strong>{{ kycCustomer?.riskLevel || '请在客户资料查看' }}</strong>（与 KYC 审核结论分开管理）</p>
        <template v-if="kyc?.current">
          <p>资料摘要：{{ kyc.current.documentSummary }}</p>
          <p v-if="kyc.current.reviewedAt">审核时间：{{ new Date(kyc.current.reviewedAt).toLocaleString() }}；审核人：{{ kyc.current.reviewedBy }}</p>
          <p v-if="kyc.current.reviewReason">审核理由：{{ kyc.current.reviewReason }}</p>
          <p v-if="kyc.current.expiresAt">有效期至：{{ new Date(kyc.current.expiresAt).toLocaleString() }}</p>
        </template>
        <div v-if="auth.has('CUSTOMER_WRITE') && (!kyc?.current || ['DRAFT', 'REJECTED', 'EXPIRED'].includes(kyc.current.status))" class="panel" style="padding:16px;margin:16px 0">
          <h3>脱敏资料草稿与提交</h3>
          <el-input v-model="kycSummary" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="仅记录虚构或脱敏的核验摘要" />
          <el-button :loading="kycSaving" style="margin-top:12px" @click="saveDraft">保存草稿</el-button>
          <el-button type="primary" :loading="kycSaving" style="margin-top:12px" @click="submitKyc">提交审核</el-button>
        </div>
        <el-button v-if="auth.has('KYC_REVIEW') && kyc?.current?.status === 'VERIFIED'" :loading="kycSaving" @click="reassessKyc">发起 KYC 后续复核</el-button>
        <div v-if="auth.has('KYC_REVIEW') && kyc?.current?.status === 'PENDING'" class="panel" style="padding:16px;margin:16px 0">
          <h3>人工审核</h3>
          <el-input v-model="reviewReason" type="textarea" :rows="2" maxlength="500" show-word-limit placeholder="填写审核依据或退回原因" />
          <div style="margin:12px 0">通过有效期：<el-date-picker v-model="reviewExpiry" type="datetime" placeholder="审核通过时必填" /></div>
          <el-button type="success" :loading="kycSaving" @click="reviewKyc('VERIFIED')">审核通过</el-button>
          <el-button type="warning" :loading="kycSaving" @click="reviewKyc('REJECTED')">退回补充</el-button>
        </div>
        <h3>操作历史</h3>
        <el-table :data="kyc?.history || []" empty-text="暂无 KYC 历史">
          <el-table-column prop="toStatus" label="状态" width="110" />
          <el-table-column prop="dataVersion" label="资料版本" width="95" />
          <el-table-column prop="reason" label="说明" min-width="170" />
          <el-table-column label="操作人 ID" width="100"><template #default="{row}"><el-tooltip :content="row.operatorId || '未知'"><span>{{ row.operatorId?.slice(0, 8) || '未知' }}</span></el-tooltip></template></el-table-column>
          <el-table-column label="时间" width="170"><template #default="{row}">{{ new Date(row.occurredAt).toLocaleString() }}</template></el-table-column>
        </el-table>
        <h3>客户风险评估</h3>
        <p>客户资料风险等级：{{ kycCustomer?.riskLevel || '未载入' }}；KYC 审核不会自动降低风险等级。</p>
        <p v-if="riskHistory.length">最近评分：{{ riskHistory[0]?.score }} / {{ riskHistory[0]?.riskLevel }}（{{ riskHistory[0]?.modelVersion }}）</p>
        <p v-else class="muted">暂无独立风险评分记录</p>
        <el-button v-if="auth.has('REPORT_READ')" link type="primary" @click="router.push({path:'/risk-scores',query:{customerId:kycCustomer?.id}})">查看风险评分与历史</el-button>
        <h3>名单筛查记录</h3>
        <el-table v-if="auth.has('SCREENING_EXECUTE')" :data="screeningRows" size="small" empty-text="暂无该客户的筛查记录">
          <el-table-column prop="queryName" label="查询名称"/><el-table-column prop="provider" label="来源"/>
          <el-table-column prop="dataMode" label="数据性质"/><el-table-column prop="status" label="状态"/>
          <el-table-column prop="matchCount" label="候选数"/>
        </el-table>
        <p v-else class="muted">当前账号无名单筛查查询权限</p>
      </div>
    </el-dialog>
  </div>
</template>
