<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from 'vue';
import {init, use, type ECharts} from 'echarts/core';
import {BarChart, LineChart, PieChart} from 'echarts/charts';
import {GridComponent, LegendComponent, TooltipComponent} from 'echarts/components';
import {CanvasRenderer} from 'echarts/renderers';
import {ElMessage} from 'element-plus';
import {http} from '../api/http';
import {useAuthStore} from '../stores/auth';

type ReportType = 'CUSTOMER_RISK'|'TRANSACTIONS'|'ALERTS'|'CASES'|'RULE_HITS';
type Column = {key:string,label:string};
type Report = {type:ReportType,from:string|null,to:string|null,generatedAt:string,timeBasis:string,
  metrics:{total:number,closedInPeriod?:number,averageInvestigationHours?:number|null,generatedAlerts?:number},
  riskDistribution:{name:string,value:number}[],currencyTotals:{currency:string,transactions:number,amount:number}[],
  trend:{day:string,created:number,closed:number}[],ruleHits:{code:string,hits:number,alerts:number}[],
  columns:Column[],content:Record<string,unknown>[],total:number,page:number,size:number};
const types:{value:ReportType,label:string}[]=[
  {value:'CUSTOMER_RISK',label:'客户风险'}, {value:'TRANSACTIONS',label:'交易统计'},
  {value:'ALERTS',label:'预警统计'}, {value:'CASES',label:'案件处理'}, {value:'RULE_HITS',label:'规则命中'}
];
const labels:Record<string,string>={LOW:'低风险',MEDIUM:'中风险',HIGH:'高风险',UNSCORED:'未评分',
  NEW:'新建',ASSIGNED:'已分派',IN_REVIEW:'审核中',CLOSED:'已关闭',ESCALATED:'已升级',
  OPEN:'待调查',INVESTIGATING:'调查中',PENDING_REVIEW:'待复核',COMPLETED:'已完成',PENDING:'待处理',FAILED:'失败',REVERSED:'已撤销'};
const statuses:Partial<Record<ReportType,string[]>>={TRANSACTIONS:['COMPLETED','PENDING','FAILED','REVERSED'],
  ALERTS:['NEW','ASSIGNED','IN_REVIEW','CLOSED','ESCALATED'],CASES:['OPEN','INVESTIGATING','PENDING_REVIEW','CLOSED']};
const auth=useAuthStore();
const allowed=computed(()=>auth.permissions.length===0||auth.has('REPORT_READ'));
const type=ref<ReportType>('CUSTOMER_RISK'),dates=ref<string[]>([]),risk=ref(''),ruleType=ref(''),status=ref('');
const ruleTypes=ref<string[]>([]),report=ref<Report|null>(null),loading=ref(false),exporting=ref(false),error=ref(''),forbidden=ref(false);
const page=ref(1),size=ref(20);
const trendEl=ref<HTMLElement>(),riskEl=ref<HTMLElement>(),rulesEl=ref<HTMLElement>();
const chartInstances:ECharts[]=[];
use([BarChart,LineChart,PieChart,GridComponent,LegendComponent,TooltipComponent,CanvasRenderer]);
const relevantStatus=computed(()=>statuses[type.value]||[]);
const showRules=computed(()=>type.value==='ALERTS'||type.value==='RULE_HITS');
const showDates=computed(()=>type.value!=='CUSTOMER_RISK');
const hasRisk=computed(()=>!!report.value?.riskDistribution.some(item=>item.value>0));
const hasTrend=computed(()=>!!report.value?.trend.some(item=>item.created>0||item.closed>0));
const hasRules=computed(()=>!!report.value?.ruleHits.some(item=>item.hits>0));
const metricCards=computed(()=>{
  if(!report.value)return [];
  const cards=[{label:type.value==='CUSTOMER_RISK'?'当前客户数':type.value==='RULE_HITS'?'规则命中数':'所选期间新增 / 发生数',value:report.value.metrics.total}];
  if(type.value==='ALERTS'||type.value==='CASES')cards.push({label:'所选期间关闭数（按关闭时间）',value:report.value.metrics.closedInPeriod||0});
  if(type.value==='RULE_HITS')cards.push({label:'由命中生成的预警数',value:report.value.metrics.generatedAlerts||0});
  if(type.value==='CASES'&&report.value.metrics.averageInvestigationHours!=null)cards.push({label:'已完成案件平均调查小时',value:report.value.metrics.averageInvestigationHours});
  return cards;
});
function params(){
  const result:Record<string,string>={};
  if(showDates.value&&dates.value.length===2){result.from=dates.value[0];result.to=dates.value[1]}
  if(risk.value)result.riskLevel=risk.value;
  if(showRules.value&&ruleType.value)result.ruleType=ruleType.value;
  if(relevantStatus.value.length&&status.value)result.status=status.value;
  return result;
}
function disposeCharts(){chartInstances.splice(0).forEach(item=>item.dispose())}
function chart(element:HTMLElement|undefined){if(!element)return null;const instance=init(element);chartInstances.push(instance);return instance}
function draw(){
  disposeCharts();if(!report.value)return;
  if(hasRisk.value)chart(riskEl.value)?.setOption({tooltip:{trigger:'item'},legend:{bottom:0},series:[{type:'pie',radius:['42%','68%'],data:report.value.riskDistribution.map(item=>({name:labels[item.name]||item.name,value:item.value}))}]});
  if(hasTrend.value)chart(trendEl.value)?.setOption({tooltip:{trigger:'axis'},legend:{top:0},grid:{top:48,bottom:44,left:44,right:20},xAxis:{type:'category',data:report.value.trend.map(item=>item.day.slice(5))},yAxis:{type:'value',minInterval:1},series:[{name:'新增 / 发生',type:'line',data:report.value.trend.map(item=>item.created)},{name:'期间关闭',type:'line',data:report.value.trend.map(item=>item.closed)}]});
  if(hasRules.value)chart(rulesEl.value)?.setOption({tooltip:{trigger:'axis'},legend:{top:0},grid:{top:48,bottom:44,left:44,right:20},xAxis:{type:'category',data:report.value.ruleHits.map(item=>item.code)},yAxis:{type:'value',minInterval:1},series:[{name:'命中',type:'bar',data:report.value.ruleHits.map(item=>item.hits)},{name:'预警',type:'bar',data:report.value.ruleHits.map(item=>item.alerts)}]});
}
async function load(){
  if(!allowed.value){forbidden.value=true;return}
  loading.value=true;error.value='';forbidden.value=false;
  try{report.value=(await http.get<Report>(`/reports/center/${type.value}`,{params:{...params(),page:page.value-1,size:size.value}})).data;
    await nextTick();draw();
  }catch(e:any){report.value=null;disposeCharts();if(e.response?.status===403)forbidden.value=true;else error.value=e.response?.data?.message||'报表加载失败'}
  finally{loading.value=false}
}
function search(){page.value=1;load()}
function changeType(){dates.value=[];risk.value='';ruleType.value='';status.value='';page.value=1;load()}
async function exportCsv(){
  exporting.value=true;
  try{const response=await http.get(`/reports/center/${type.value}/csv`,{params:params(),responseType:'blob'});
    const disposition=String(response.headers['content-disposition']||'');
    const encoded=/filename\*=UTF-8''([^;]+)/i.exec(disposition)?.[1];
    const filename=encoded?decodeURIComponent(encoded):`aml-center-${type.value.toLowerCase()}.csv`;
    const url=URL.createObjectURL(response.data);const link=document.createElement('a');link.href=url;link.download=filename;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
    ElMessage.success('CSV 已导出');
  }catch(e:any){if(e.response?.status===403){forbidden.value=true;ElMessage.error('无权导出报表')}
    else if(e.response?.data instanceof Blob){const body=await e.response.data.text();let message='CSV 导出失败';try{message=JSON.parse(body).message||message}catch{}ElMessage.error(message)}
    else ElMessage.error('CSV 导出失败')}
  finally{exporting.value=false}
}
function display(value:unknown){if(value==null||value==='')return '—';if(typeof value==='string'&&/^\d{4}-\d\d-\d\dT/.test(value))return new Date(value).toLocaleString('zh-CN',{timeZone:'Asia/Shanghai'});return labels[String(value)]||String(value)}
const resize=()=>chartInstances.forEach(item=>item.resize());
onMounted(async()=>{if(allowed.value){try{ruleTypes.value=(await http.get<string[]>('/reports/center/rule-types')).data}catch{ruleTypes.value=[]}}await load();window.addEventListener('resize',resize)});
onBeforeUnmount(()=>{window.removeEventListener('resize',resize);disposeCharts()});
watch(()=>auth.permissions,()=>{if(allowed.value&&forbidden.value)load()});
</script>

<template><div class="reports">
  <header class="intro"><div><p class="eyebrow">AML / ANALYTICS</p><h2>统计报表中心</h2><p>按真实业务记录统计，筛选条件同时应用于图表、明细与导出。</p></div><span v-if="report" class="generated">生成于 {{display(report.generatedAt)}}</span></header>
  <el-result v-if="forbidden" icon="warning" title="无权访问报表" sub-title="需要 REPORT_READ 权限，请联系管理员。"/>
  <template v-else>
    <section class="panel filters"><el-form inline label-position="top" @submit.prevent="search">
      <el-form-item label="报表类型"><el-select v-model="type" style="width:170px" @change="changeType"><el-option v-for="item in types" :key="item.value" :label="item.label" :value="item.value"/></el-select></el-form-item>
      <el-form-item v-if="showDates" label="统计日期（北京时间）"><el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" range-separator="至" start-placeholder="开始" end-placeholder="结束"/></el-form-item>
      <el-form-item label="风险等级"><el-select v-model="risk" clearable placeholder="全部" style="width:130px"><el-option v-for="item in ['LOW','MEDIUM','HIGH']" :key="item" :label="labels[item]" :value="item"/></el-select></el-form-item>
      <el-form-item v-if="showRules" label="规则类型"><el-select v-model="ruleType" clearable placeholder="全部" style="width:160px"><el-option v-for="item in ruleTypes" :key="item" :label="item" :value="item"/></el-select></el-form-item>
      <el-form-item v-if="relevantStatus.length" label="处理状态"><el-select v-model="status" clearable placeholder="全部" style="width:140px"><el-option v-for="item in relevantStatus" :key="item" :label="labels[item]||item" :value="item"/></el-select></el-form-item>
      <el-form-item label="操作"><el-button type="primary" :loading="loading" @click="search">查询</el-button><el-button :loading="exporting" :disabled="!report" @click="exportCsv">导出 CSV</el-button></el-form-item>
    </el-form></section>
    <el-alert v-if="error" type="error" :title="error" :closable="false" class="notice"><template #default><el-button size="small" @click="load">重新加载</el-button></template></el-alert>
    <div v-loading="loading"><template v-if="report">
      <el-alert class="notice" type="info" :closable="false" :title="report.timeBasis"/>
      <div class="cards"><div v-for="card in metricCards" :key="card.label" class="card"><span>{{card.label}}</span><strong>{{card.value}}</strong></div></div>
      <section v-if="type==='TRANSACTIONS'" class="panel"><h3>分币种金额汇总</h3><el-table :data="report.currencyTotals" empty-text="无交易数据"><el-table-column prop="currency" label="币种"/><el-table-column prop="transactions" label="笔数"/><el-table-column prop="amount" label="金额（不跨币种相加）"/></el-table></section>
      <div class="charts"><section class="panel"><h3>{{type==='CASES'?'案件优先级分布':'风险分布'}}</h3><div v-if="hasRisk" ref="riskEl" class="chart"></div><el-empty v-else description="所选条件下暂无数据" :image-size="70"/></section>
        <section v-if="showDates" class="panel"><h3>按日趋势</h3><div v-if="hasTrend" ref="trendEl" class="chart"></div><el-empty v-else description="所选期间暂无记录" :image-size="70"/></section>
        <section v-if="type==='RULE_HITS'" class="panel"><h3>规则命中与预警</h3><div v-if="hasRules" ref="rulesEl" class="chart"></div><el-empty v-else description="所选期间暂无命中" :image-size="70"/></section></div>
      <section class="panel details"><div class="section-head"><h3>明细记录</h3><span>共 {{report.total}} 条；CSV 最多导出 5000 条</span></div>
        <el-table :data="report.content" empty-text="所选条件下暂无明细" stripe><el-table-column v-for="column in report.columns" :key="column.key" :label="column.label" min-width="130" show-overflow-tooltip><template #default="scope">{{display(scope.row[column.key])}}</template></el-table-column></el-table>
        <el-pagination v-if="report.total>0" v-model:current-page="page" v-model:page-size="size" :total="report.total" :page-sizes="[10,20,50,100]" layout="total, sizes, prev, pager, next" class="pagination" @current-change="load" @size-change="search"/>
      </section>
    </template><el-empty v-else-if="!error&&!loading" description="暂无报表"/></div>
  </template>
</div></template>

<style scoped>.reports{max-width:1440px;margin:auto}.intro{display:flex;justify-content:space-between;align-items:end;margin-bottom:20px}.intro h2{font-size:28px;margin:3px 0 8px;color:#17324d}.intro p{color:#64748b;margin:0}.eyebrow{font-size:11px;letter-spacing:.22em;font-weight:700;color:#0e7490!important}.generated{color:#64748b;font-size:12px}.filters{padding:18px 20px 0;margin-bottom:16px}.filters :deep(.el-form-item){margin-bottom:18px}.notice{margin-bottom:16px}.cards{display:flex;flex-wrap:wrap;gap:14px;margin-bottom:16px}.card{flex:1;min-width:180px;background:linear-gradient(125deg,#eaf4f3,#f7faf9);border-left:3px solid #0e7490;border-radius:8px;padding:18px 22px}.card span{display:block;color:#52677a;font-size:13px}.card strong{display:block;font-size:28px;color:#17324d;margin-top:7px}.charts{display:grid;grid-template-columns:repeat(auto-fit,minmax(330px,1fr));gap:16px;margin:16px 0}.charts .panel{min-height:330px}.panel h3{margin:0 0 14px}.chart{height:275px}.details{margin-bottom:24px}.section-head{display:flex;justify-content:space-between;color:#64748b}.pagination{justify-content:flex-end;margin-top:16px}@media(max-width:640px){.intro{display:block}.cards{display:grid;grid-template-columns:1fr 1fr}.card{min-width:0}.charts{grid-template-columns:1fr}.filters{padding:12px}.generated{display:block;margin-top:9px}}</style>
