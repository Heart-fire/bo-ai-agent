<template>
  <section class="preparation" aria-labelledby="preparation-title">
    <header class="workspace-header">
      <div><span class="eyebrow">从查证到准备</span><h2 id="preparation-title">我的办事准备</h2></div>
      <button type="button" class="quiet" :disabled="busy || loading" @click="refreshTasks">刷新任务</button>
    </header>
    <p class="workspace-note">政策问题直接在问答页解决；这里仅在你需要时保存个人材料进度，不向官方提交申请。</p>

    <form class="preparation-form" @submit.prevent="generate">
      <label>办理事项<input v-model.trim="form.matter" maxlength="200" required placeholder="例如：灵活就业社会保险补贴" /></label>
      <div class="form-pair">
        <label>办理地区<input v-model.trim="form.region" maxlength="100" required placeholder="北京市及具体区" /></label>
        <label>预计办理日期<input v-model="form.asOf" type="date" required /></label>
      </div>
      <label>申请人情况<textarea v-model.trim="form.applicant" maxlength="2000" required rows="3" placeholder="只填写影响判断的情况，例如就业状态、参保情况；无需身份证号等敏感信息。"></textarea></label>
      <div class="form-actions">
        <span class="phase" role="status">{{ phase }}</span>
        <button v-if="busy" type="button" class="quiet" @click="cancel">停止生成</button>
        <button class="primary" type="submit" :disabled="busy || !ready">{{ busy ? '正在整理…' : '查证并生成清单' }}</button>
      </div>
    </form>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <article v-if="draft" class="draft-card">
      <div class="card-heading"><h3>{{ draft.snapshot.proposal.title }}</h3><span class="state" :class="draft.state">{{ stateLabel(draft.state) }}</span></div>
      <p class="scope">{{ draft.snapshot.request.region }} · {{ draft.snapshot.request.asOf }} · {{ draft.snapshot.request.matter }}</p>
      <div v-if="draft.snapshot.proposal.questions.length" class="questions">
        <strong>继续前需要核对</strong>
        <ul><li v-for="question in draft.snapshot.proposal.questions" :key="question">{{ question }}</li></ul>
        <p>请补充上方申请人情况后重新生成；原草稿会保留。</p>
      </div>
      <ol class="material-list">
        <li v-for="(item, index) in draft.snapshot.proposal.items" :key="index">
          <div><strong>{{ item.name }}</strong><span class="requirement">{{ item.requirement === 'CONDITIONAL' ? '符合条件时准备' : '依据提及的材料' }}</span></div>
          <p v-if="item.condition">适用条件：{{ item.condition }}</p>
          <blockquote>{{ item.quote }}</blockquote>
          <a v-if="sourceFor(item.evidenceId)" :href="`#draft-${draft.id}-${item.evidenceId}`">查看依据 {{ item.evidenceId.replace('E', '') }}</a>
        </li>
      </ol>
      <EvidenceSources :sources="draft.snapshot.evidence" :prefix="`draft-${draft.id}`" />
      <ul class="warnings"><li v-for="warning in draft.snapshot.proposal.warnings" :key="warning">{{ warning }}</li></ul>
      <template v-if="draft.state === 'READY'">
        <label class="acknowledgement"><input v-model="acknowledged" type="checkbox" :disabled="saving || !!savedTaskId" />我已核对材料、适用条件和提醒，同意保存为个人准备清单。</label>
        <button type="button" class="primary confirm" :disabled="!acknowledged || saving || !!savedTaskId" @click="confirm">{{ savedTaskId ? '已保存到我的任务' : saving ? '正在保存…' : '确认并保存任务' }}</button>
      </template>
    </article>

    <section class="saved-tasks" aria-labelledby="tasks-title">
      <div class="card-heading"><h3 id="tasks-title">已保存的准备任务</h3><span class="task-count">{{ tasks.length }} 项</span></div>
      <p v-if="!tasks.length" class="empty">{{ loading ? '正在读取任务…' : '确认清单后，任务会保存在这里，刷新页面仍可查看。' }}</p>
      <article v-for="task in tasks" :key="task.id" class="task-card">
        <div class="card-heading"><h4>{{ task.snapshot.proposal.title }}</h4><span class="state">{{ task.state === 'READY_TO_CHECK' ? '材料已勾选，待官方核对' : '准备中' }}</span></div>
        <p class="scope">{{ task.snapshot.request.region }} · {{ task.snapshot.request.asOf }}</p>
        <progress :value="task.preparedItems.length" :max="task.snapshot.proposal.items.length" :aria-label="`${task.preparedItems.length}项材料已准备`"></progress>
        <label v-for="(item, index) in task.snapshot.proposal.items" :key="index" class="task-item">
          <input type="checkbox" :checked="task.preparedItems.includes(index)" :disabled="updating === task.id" @change="mark(task, index, $event.target.checked)" />
          <span>{{ item.name }}<small v-if="item.condition">{{ item.condition }}</small></span>
        </label>
        <span class="task-footnote">依据与条件保存为确认时快照；办理前仍需核对更新。</span>
        <details class="saved-evidence">
          <summary>查看确认时的依据与提醒</summary>
          <p>申请情况：{{ task.snapshot.request.applicant }}</p>
          <EvidenceSources :sources="task.snapshot.evidence" :prefix="`task-${task.id}`" />
          <ul><li v-for="warning in task.snapshot.proposal.warnings" :key="warning">{{ warning }}</li></ul>
        </details>
      </article>
    </section>
    <p class="privacy-note">当前按此浏览器凭证保存，不支持账号同步。清除浏览器凭证后无法找回任务。</p>
  </section>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount } from 'vue'
import EvidenceSources from './EvidenceSources.vue'
import { openPreparationWorkspace, listPreparationTasks, getPreparationDraft, generatePreparation,
  confirmPreparation, updatePreparationProgress } from '../api'

const props = defineProps({ model: { type: String, default: '' } })
const now = new Date()
const today = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
const form = reactive({ matter: '', region: '北京市', asOf: today, applicant: '' })
const ready = ref(false), busy = ref(false), loading = ref(false), saving = ref(false)
const acknowledged = ref(false), savedTaskId = ref(''), updating = ref('')
const draft = ref(null), tasks = ref([]), error = ref(''), phase = ref('')
let stream = null

const message = e => e.response?.data?.message || '当前操作未完成，请稍后重试。'
const stateLabel = state => ({ READY: '待你核对', NEEDS_INPUT: '需要补充条件', NEEDS_EVIDENCE: '依据不足', NEEDS_REVIEW: '来源待核实' }[state] || state)
const sourceFor = id => draft.value?.snapshot.evidence.find(item => item.id === id)

async function refreshTasks() {
  loading.value = true
  try { tasks.value = await listPreparationTasks() }
  catch (e) { error.value = message(e) }
  finally { loading.value = false }
}

function remember(id) {
  try { localStorage.setItem('preparationDraftId', id) } catch { /* 存储不可用时仍可使用当前页面。 */ }
}

async function generate() {
  if (busy.value || !ready.value) return
  error.value = ''; phase.value = '正在连接…'; busy.value = true
  draft.value = null; acknowledged.value = false; savedTaskId.value = ''
  stream = generatePreparation({ ...form }, props.model)
  stream.addEventListener('phase', e => { phase.value = JSON.parse(e.data).message })
  stream.addEventListener('draft', e => {
    draft.value = JSON.parse(e.data); remember(draft.value.id); phase.value = '清单已生成，请核对'
  })
  stream.addEventListener('preparation_error', e => { error.value = JSON.parse(e.data).message })
  stream.onmessage = e => {
    if (e.data === '[DONE]') { finish(); return }
    try { const value = JSON.parse(e.data); if (value.type === 'error') error.value = value.message } catch { /* 忽略非业务消息。 */ }
  }
  stream.onerror = e => { error.value = e.message || '连接已中断，可重新生成或刷新后核对草稿。'; finish() }
}

function finish() { stream?.close(); stream = null; busy.value = false; if (!draft.value) phase.value = '' }
function cancel() { finish(); phase.value = '已停止本次生成' }

async function confirm() {
  if (!draft.value || saving.value || !acknowledged.value || savedTaskId.value) return
  saving.value = true; error.value = ''
  try {
    const task = await confirmPreparation(draft.value.id, { operationKey: `confirm_${draft.value.id}`,
      payloadHash: draft.value.payloadHash, acknowledgeUncertainty: acknowledged.value })
    savedTaskId.value = task.id
    await refreshTasks()
  } catch (e) { error.value = message(e) }
  finally { saving.value = false }
}

async function mark(task, itemIndex, prepared) {
  updating.value = task.id; error.value = ''
  try {
    const updated = await updatePreparationProgress(task.id, { revision: task.revision, itemIndex, prepared })
    tasks.value = tasks.value.map(item => item.id === updated.id ? updated : item)
  } catch (e) { error.value = message(e); await refreshTasks() }
  finally { updating.value = '' }
}

onMounted(async () => {
  try {
    await openPreparationWorkspace(); ready.value = true
    await refreshTasks()
    let id
    try { id = localStorage.getItem('preparationDraftId') } catch { /* 不依赖浏览器存储完成保存。 */ }
    if (id) {
      try {
        draft.value = await getPreparationDraft(id)
        Object.assign(form, draft.value.snapshot.request)
        savedTaskId.value = tasks.value.find(task => task.draftId === id)?.id || ''
      } catch { /* 失效或属于旧凭证的草稿不再恢复。 */ }
    }
  } catch (e) { error.value = message(e) }
})
onBeforeUnmount(finish)
</script>

<style scoped>
.preparation { color: #24352f; font-size: 14px; }
.workspace-header, .card-heading, .form-actions { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.eyebrow { color: #73847b; font-size: 11px; letter-spacing: .12em; }
h2 { font-size: 24px; letter-spacing: -.04em; margin: 5px 0; font-family: 'Songti SC', 'SimSun', serif; }
h3, h4 { margin: 0; font-weight: 600; } h3 { font-size: 16px; } h4 { font-size: 14px; }
.workspace-note, .scope, .privacy-note, .empty { color: #77837b; font-size: 12px; line-height: 1.7; }
.preparation-form { border-top: 1px solid #dfe7df; margin-top: 20px; padding-top: 20px; display: grid; gap: 14px; }
label:not(.task-item):not(.acknowledgement) { display: grid; gap: 7px; font-size: 12px; font-weight: 600; }
.form-pair { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; }
input:not([type=checkbox]), textarea { box-sizing: border-box; min-width: 0; width: 100%; background: #fff; border: 1px solid #d6ded5; border-radius: 7px; padding: 10px 11px; font: inherit; color: #24352f; }
textarea { resize: vertical; line-height: 1.6; }
input:focus, textarea:focus { outline: 2px solid #bacfbf; outline-offset: 2px; }
button { cursor: pointer; font: inherit; border-radius: 7px; padding: 9px 13px; font-size: 12px; }
button:disabled { cursor: default; opacity: .5; }
.primary { background: #254f3d; color: #fff; border: 1px solid #254f3d; }
.primary:hover:not(:disabled) { background: #173b2b; }
.quiet { background: transparent; border: 1px solid #d6ded5; color: #526c5e; }
.phase { font-size: 11px; color: #7a867e; margin-right: auto; }
.error { padding: 12px; background: #fff0ed; color: #9c372d; border-left: 3px solid #bc6559; }
.draft-card { border: 1px solid #cfdcce; border-top: 3px solid #527c59; background: #fff; padding: 20px; border-radius: 5px; margin: 22px 0; }
.state { flex-shrink: 0; font-size: 10px; color: #54705c; background: #eef4eb; padding: 5px 7px; border-radius: 4px; }
.NEEDS_INPUT, .NEEDS_EVIDENCE, .NEEDS_REVIEW { background: #fcf0d9; color: #956d2c; }
.questions { font-size: 12px; background: #fbf6e9; padding: 13px; line-height: 1.7; }
.questions p { margin-bottom: 0; color: #7d7258; }
.material-list { padding-left: 20px; line-height: 1.7; }
.material-list li { padding: 12px 0; border-bottom: 1px solid #eff1ea; }
.requirement { display: inline-block; margin-left: 8px; color: #8b9389; font-size: 10px; }
.material-list p, .material-list a { font-size: 12px; }.material-list a { color: #53755c; }
blockquote { font-size: 12px; color: #7e867b; margin: 9px 0; padding: 5px 11px; border-left: 2px solid #dbe5d5; }
.warnings { font-size: 11px; line-height: 1.7; color: #8a7959; padding-left: 16px; }
.acknowledgement { display: flex; gap: 8px; align-items: flex-start; font-size: 12px; line-height: 1.7; margin: 18px 0 12px; }
input[type=checkbox] { accent-color: #315c42; width: 15px; height: 15px; flex-shrink: 0; margin-top: 3px; }
.saved-tasks { margin-top: 28px; border-top: 1px solid #dfe7df; padding-top: 20px; }
.task-count { color: #85917f; font-size: 11px; }
.task-card { padding: 17px 0; border-bottom: 1px solid #e6eadf; }
progress { width: 100%; height: 4px; border: 0; appearance: none; margin: 6px 0 12px; }
progress::-webkit-progress-bar { background: #e7eddf; border-radius: 5px; } progress::-webkit-progress-value { background: #719170; border-radius: 5px; }
.task-item { display: flex; gap: 10px; align-items: flex-start; padding: 7px 0; line-height: 1.5; font-size: 13px; }
.task-item small { display: block; font-size: 11px; color: #87917e; }
.task-footnote { display: block; font-size: 10px; color: #9a9e91; padding-top: 12px; }
.saved-evidence { margin-top: 10px; font-size: 11px; line-height: 1.7; color: #7f8d7c; }
.saved-evidence summary { cursor: pointer; color: #53755c; } .saved-evidence a { color: #53755c; }
.privacy-note { margin-top: 24px; font-size: 10px; }
@media(max-width: 640px) { .form-pair { grid-template-columns: 1fr; } .draft-card { padding: 14px; } .card-heading { align-items: flex-start; } }
</style>
