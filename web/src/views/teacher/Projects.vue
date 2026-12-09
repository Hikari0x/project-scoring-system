<template>
  <AppLayout :menus="menus">
    <div class="page-title">项目管理</div>

    <div class="toolbar">
      <button class="btn btn-primary" @click="openImport">添加 Git 项目</button>
      <span class="text-muted hint">仅教师可添加 Git 项目；Git 项目在线运行由远程仓库承担，本地仅内置项目提供沙箱</span>
    </div>

    <div class="card">
      <template v-if="store.loaded">
        <div class="table-wrap">
          <table class="table">
        <thead>
          <tr>
            <th>项目名</th>
            <th>归属人</th>
            <th>描述</th>
            <th>状态</th>
            <th class="num">评分人数</th>
            <th class="num">最终成绩 F</th>
            <th class="num">评测分</th>
            <th>沙箱</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <template v-for="p in store.projects" :key="p.id">
            <tr>
              <td>
                {{ p.title }}
                <span v-if="p.builtin" class="badge">内置</span>
                <a v-if="repoLink(p)" class="demo-link" :href="repoLink(p)" target="_blank" rel="noopener" title="前往远程仓库">仓库↗</a>
                <a v-if="p.demoUrl" class="demo-link" :href="p.demoUrl" target="_blank" rel="noopener" title="演示材料">演示↗</a>
              </td>
              <td class="owner-cell">{{ p.publisherName || '—' }}<span v-if="p.publisherId === currentUserId" class="badge">我</span></td>
              <td class="text-muted desc-cell">{{ p.description }}</td>
              <td>
                <div><StatusTag :status="p.status" /></div>
                <div v-if="p.status === 'SCORING' && p.scoringDeadline" class="deadline-hint">截止 {{ fmtDeadline(p.scoringDeadline) }}</div>
              </td>
              <td class="num">{{ p.n }}</td>
              <td class="num mono">{{ fmtF(p.F) }}</td>
              <td class="num mono">{{ p.reviewScore == null ? '—' : p.reviewScore.toFixed(1) }}</td>
              <td>
                <div><StatusTag :status="p.runStatus" /></div>
                <div v-if="p.runStatus === 'RUNNING' && p.runPort" class="sandbox-link">
                  <a class="link" :href="runUrl(p.id)" target="_blank" rel="noopener">打开沙箱</a>
                </div>
              </td>
              <td class="ops">
                <!-- 内部评测 -->
                <button
                  v-if="p.status === 'IMPORTED' || p.status === 'IN_REVIEW'"
                  class="btn btn-ghost"
                  @click="openReview(p)"
                >内部评测</button>
                <!-- 开启/关闭评分（开关可来回切换：开启后关闭，关闭后仍可重新开启） -->
                <button
                  v-else-if="p.status === 'PENDING' || p.status === 'FINISHED'"
                  class="btn btn-ghost"
                  @click="onOpen(p)"
                >{{ p.status === 'FINISHED' ? '重新开启' : '开启评分' }}</button>
                <button
                  v-else-if="p.status === 'SCORING'"
                  class="btn btn-danger"
                  @click="onClose(p)"
                >关闭评分</button>
                <!-- 教师参与评分（评分中项目，教师评分计入 F） -->
                <button
                  v-if="p.status === 'SCORING'"
                  class="btn btn-ghost"
                  @click="toggleScorePanel(p)"
                >{{ scorePanelOpen[p.id] ? '收起评分' : '参与评分' }}</button>
                <!-- 沙箱运行/回收 -->
                <button
                  v-if="canRun(p)"
                  class="btn btn-ghost"
                  :disabled="p.runStatus === 'STARTING' || runBusy[p.id]"
                  @click="onRun(p)"
                >{{ runBusy[p.id] || p.runStatus === 'STARTING' ? '启动中…' : '运行测试' }}</button>
                <button
                  v-if="p.runStatus === 'RUNNING' || p.runStatus === 'STARTING'"
                  class="btn btn-ghost"
                  :disabled="stopBusy[p.id]"
                  @click="onStop(p)"
                >{{ stopBusy[p.id] ? '回收中…' : '回收环境' }}</button>
                <!-- 删除项目（v1.22：仅归属人本人或管理员；内置演示项目谁都不能删） -->
                <button
                  v-if="canDelete(p)"
                  class="btn btn-danger"
                  @click="onDelete(p)"
                >删除</button>
                <!-- 编辑资料：标题/描述/演示链接（不可运行项目的核心评分证据） -->
                <button
                  v-if="!p.builtin"
                  class="btn btn-ghost"
                  @click="openEdit(p)"
                >编辑</button>
              </td>
            </tr>
            <!-- 教师参与评分展开区 -->
            <tr v-if="scorePanelOpen[p.id]">
              <td colspan="9">
                <div class="score-box">
                  <div class="score-title">参与评分：{{ p.title }}（教师评分与其他评委一致，计入 F）</div>
                  <div v-if="scoreLoading[p.id]" class="text-muted">加载中…</div>
                  <template v-else>
                    <div v-for="item in p.templateItems" :key="item.id" class="dim-row">
                      <span class="dim-name">{{ item.dimensionName }}<span class="text-muted">（权重 {{ item.weight }}%）</span></span>
                      <input
                        v-model.number="scoreForm[p.id][item.id]"
                        type="number"
                        class="input dim-input"
                        :class="{ 'input-error': scoreAttempted[p.id] && invalidScore(scoreForm[p.id][item.id]) }"
                        min="0"
                        max="100"
                        placeholder="0~100"
                        @input="scoreAttempted[p.id] = false; clampInput(scoreForm[p.id], item.id)"
                      />
                    </div>
                    <div v-if="scoreAttempted[p.id]" class="field-error">每个维度都需在 0~100 之间打分</div>
                    <div class="score-actions">
                      <span v-if="store.myScoreOf(p.id) != null" class="text-muted">
                        已打分：{{ store.myScoreOf(p.id).toFixed(1) }} 分（提交可更新）
                      </span>
                      <button
                        class="btn btn-primary"
                        :disabled="scoreSubmitting[p.id]"
                        @click="doScore(p)"
                      >{{ store.myScoreOf(p.id) != null ? '更新打分' : '提交打分' }}</button>
                    </div>
                  </template>
                </div>
              </td>
            </tr>
          </template>
        </tbody>
        </table>
        </div>
        <EmptyState v-if="!store.projects.length" text="暂无项目" />
      </template>
      <ErrorState v-else-if="loadError" :text="loadError" @retry="reload" />
      <LoadingState v-else text="正在加载项目列表…" />
    </div>

    <!-- 添加 Git 项目弹窗 -->
    <div class="modal-mask" v-if="showImport" @click.self="showImport = false">
      <div class="modal-card wide">
        <div class="modal-title">添加 Git 项目（仅教师）</div>
        <div class="field">
          <label>Git 仓库地址 *</label>
          <input
            v-model.trim="importForm.repoUrl"
            class="input"
            :class="{ 'input-error': importErrors.repoUrl }"
            placeholder="https://github.com/xxx/yyy.git 或 git@… 或本地路径"
            @input="importErrors.repoUrl = ''"
          />
          <div v-if="importErrors.repoUrl" class="field-error">{{ importErrors.repoUrl }}</div>
        </div>
        <div class="field">
          <label>项目标题（选填）</label>
          <input v-model.trim="importForm.title" class="input" placeholder="留空自动读取仓库名称" />
        </div>
        <div class="field">
          <label>项目描述（选填）</label>
          <textarea v-model.trim="importForm.description" class="input" rows="2" placeholder="留空自动读取仓库 README 简介"></textarea>
        </div>
        <div class="field">
          <label>演示材料链接（选填）</label>
          <input
            v-model.trim="importForm.demoUrl"
            class="input"
            :class="{ 'input-error': importErrors.demoUrl }"
            placeholder="https:// 演示视频/截图页/发布页；移动端、桌面等不可运行项目的核心评分证据"
            @input="importErrors.demoUrl = ''"
          />
          <div v-if="importErrors.demoUrl" class="field-error">{{ importErrors.demoUrl }}</div>
        </div>
        <div class="field">
          <label>评分模板 *</label>
          <select
            v-model.number="importForm.templateId"
            class="input"
            :class="{ 'input-error': importErrors.templateId }"
            @change="onTemplateChange"
          >
            <option :value="null" disabled>请选择模板</option>
            <option v-for="t in store.templates" :key="t.id" :value="t.id">
              {{ t.name }}（{{ t.items.map((i) => `${i.dimensionName} ${i.weight}%`).join('、') }}）
            </option>
          </select>
          <div v-if="importErrors.templateId" class="field-error">{{ importErrors.templateId }}</div>
        </div>
        <div class="field" v-if="selectedTemplate">
          <label>维度权重（默认用模板权重；可微调，合计必须 100%）</label>
          <div class="weight-grid">
            <div v-for="item in selectedTemplate.items" :key="item.id" class="weight-row">
              <span class="weight-name">{{ item.dimensionName }}</span>
              <input
                v-model.number="weightForm[item.id]"
                type="number"
                class="input weight-input"
                :class="{ 'input-error': importErrors.weights }"
                min="0"
                max="100"
                @input="importErrors.weights = ''"
              />
              <span class="text-muted">%</span>
            </div>
          </div>
          <div v-if="importErrors.weights" class="field-error">{{ importErrors.weights }}</div>
          <div v-else class="text-muted weight-sum">权重合计：{{ weightSum }}%</div>
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="showImport = false">取消</button>
          <button class="btn btn-primary" :disabled="importing" @click="doImport">
            {{ importing ? '克隆中…' : '导入' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 编辑项目资料弹窗：标题/描述/演示链接 -->
    <div class="modal-mask" v-if="editing" @click.self="editing = null">
      <div class="modal-card wide">
        <div class="modal-title">编辑项目资料：{{ editing.title }}</div>
        <div class="field">
          <label>项目标题</label>
          <input
            v-model.trim="editForm.title"
            class="input"
            :class="{ 'input-error': editErrors.title }"
            @input="editErrors.title = ''"
          />
          <div v-if="editErrors.title" class="field-error">{{ editErrors.title }}</div>
        </div>
        <div class="field">
          <label>项目描述</label>
          <textarea v-model.trim="editForm.description" class="input" rows="3"></textarea>
        </div>
        <div class="field">
          <label>演示材料链接（视频/截图页/发布页；传空可清除）</label>
          <input
            v-model.trim="editForm.demoUrl"
            class="input"
            :class="{ 'input-error': editErrors.demoUrl }"
            placeholder="https://…"
            @input="editErrors.demoUrl = ''"
          />
          <div v-if="editErrors.demoUrl" class="field-error">{{ editErrors.demoUrl }}</div>
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="editing = null">取消</button>
          <button class="btn btn-primary" :disabled="editSubmitting" @click="doEdit">
            {{ editSubmitting ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 内部评测弹窗 -->
    <div class="modal-mask" v-if="reviewing" @click.self="reviewing = null">
      <div class="modal-card wide">
        <div class="modal-title">内部评测：{{ reviewing.title }}</div>
        <div class="text-muted" style="margin-bottom:10px;font-size:13px">
          教师按模板逐维度打分（0~100），加权总分 ≥60 发布到测试列表，&lt;60 驳回可重评。评测分仅教师可见，不计入最终成绩。
        </div>
        <div v-for="item in reviewing.templateItems" :key="item.id" class="review-row">
          <span class="review-name">{{ item.dimensionName }}（权重 {{ item.weight }}%）</span>
          <input
            v-model.number="reviewForm[item.id]"
            type="number"
            class="input score-input"
            :class="{ 'input-error': reviewAttempted && invalidScore(reviewForm[item.id]) }"
            min="0"
            max="100"
            placeholder="0~100"
            @input="reviewAttempted = false; clampInput(reviewForm, item.id)"
          />
        </div>
        <div v-if="reviewAttempted" class="field-error">每个维度都需在 0~100 之间打分</div>
        <div class="field" style="margin-top:12px">
          <label>评测意见（驳回时建议填写）</label>
          <textarea v-model.trim="reviewNote" class="input" rows="2" placeholder="选填"></textarea>
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="reviewing = null">取消</button>
          <button class="btn btn-primary" :disabled="reviewSubmitting" @click="doReview">
            {{ reviewSubmitting ? '提交中…' : '提交评测' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 开启评分弹窗：读取当前时间 + 截止方式二选一（限时/不限时），确认后开启 -->
    <div class="modal-mask" v-if="opening" @click.self="opening = null">
      <div class="modal-card">
        <div class="modal-title">开启评分：{{ opening.title }}</div>
        <div class="field">
          <label>当前时间（系统读取）</label>
          <input class="input" :value="nowText" disabled />
        </div>
        <div class="field">
          <label>截止方式（二选一）</label>
          <div class="mode-row">
            <label class="radio-line">
              <input type="radio" value="deadline" v-model="openForm.mode" />
              限时（设置截止时间，到期自动结束）
            </label>
            <label class="radio-line">
              <input type="radio" value="unlimited" v-model="openForm.mode" />
              不限时（持续评分，手动关闭才结束）
            </label>
          </div>
        </div>
        <div class="field" v-if="openForm.mode === 'deadline'">
          <label>评分截止时间 *</label>
          <input v-model="openForm.deadline" type="datetime-local" class="input" />
          <div class="text-muted" style="font-size:12px;margin-top:4px">
            截止时间到达后评分自动结束（F 冻结并公布）；结束前教师也可随时手动关闭。
          </div>
        </div>
        <div v-else class="text-muted" style="margin-bottom:12px;font-size:13px">
          不限时：评分持续进行，由教师点击「关闭评分」结束。
        </div>
        <div class="modal-actions">
          <button class="btn btn-ghost" @click="opening = null">取消</button>
          <button class="btn btn-primary" @click="doOpen">确认开启</button>
        </div>
      </div>
    </div>

    <!-- 回收确认 -->
    <ConfirmDialog
      v-if="stopping"
      title="回收沙箱环境"
      :content="`确定回收「${stopping.title}」的沙箱环境吗？运行进程将被结束；内置项目的一次性数据库会重置。`"
      ok-text="确认回收"
      :busy="stopBusy[stopping.id]"
      @confirm="doStop"
      @cancel="stopping = null"
    />

    <!-- 关闭评分确认 -->
    <ConfirmDialog
      v-if="closing"
      title="关闭评分"
      :content="`确定关闭「${closing.title}」的评分吗？关闭后 F 将冻结并公布，同时计算每位评委的准确度，且不可再打分。`"
      ok-text="确认关闭"
      :busy="closeBusy"
      @confirm="doClose"
      @cancel="closing = null"
    />

    <!-- 删除项目确认 -->
    <ConfirmDialog
      v-if="deleting"
      title="删除项目"
      :content="`确定删除「${deleting.title}」吗？将同时清理：运行容器与镜像、本地源码（data/projects/${deleting.id}）、${deleting.n} 条评分记录及全部关联数据，操作不可恢复。`"
      ok-text="确认删除"
      :busy="deleteBusy"
      @confirm="doDelete"
      @cancel="deleting = null"
    />
  </AppLayout>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import AppLayout from '../../components/AppLayout.vue'
import StatusTag from '../../components/StatusTag.vue'
import EmptyState from '../../components/EmptyState.vue'
import LoadingState from '../../components/LoadingState.vue'
import ErrorState from '../../components/ErrorState.vue'
import ConfirmDialog from '../../components/ConfirmDialog.vue'
import { useDataStore } from '../../store/data.js'
import { toast } from '../../utils/toast.js'

const menus = [
  { label: '项目管理', path: '/teacher/projects' },
  { label: '待审核', path: '/teacher/review' },
  { label: '项目结果', path: '/teacher/result' },
  { label: '学生得分', path: '/teacher/students' },
  { label: '教师账号', path: '/teacher/teachers' },
]

const store = useDataStore()
import { useUserStore } from '../../store/user.js'
const userStore = useUserStore()
// 前端仅用于按钮显隐；后端是唯一权威（AdminPolicy 按 app.admin.username 判定）。
// admin 由登录响应下发，前端不再硬编码默认账号，避免配置 APP_ADMIN_USERNAME 后按钮误隐藏/误显示。
const currentUserId = computed(() => userStore.currentUser?.id)
const isAdmin = computed(() => userStore.currentUser?.admin === true)
function canDelete(p) {
  if (p.builtin) return false
  return isAdmin.value || p.publisherId === currentUserId.value
}

const showImport = ref(false)
const importing = ref(false)
const importForm = reactive({ repoUrl: '', title: '', description: '', demoUrl: '', templateId: null })
const weightForm = reactive({}) // templateItemId -> weight
// 导入弹窗内联错误：提交时填充，输入时清除
const importErrors = reactive({ repoUrl: '', templateId: '', demoUrl: '', weights: '' })

const reviewing = ref(null) // Project
const reviewForm = reactive({}) // projectTemplateItemId -> value
// 提交中标志：按钮禁用与文案跟随它；reviewing 是弹窗打开标志（持有 Project 对象，恒 truthy），
// 此前误用 reviewing 做禁用条件导致"提交评测"按钮永远点不了
const reviewSubmitting = ref(false)
const reviewAttempted = ref(false) // 提交过一次后对非法输入标红
const reviewNote = ref('')

const stopping = ref(null) // {id, title}

// 教师参与评分（评分中项目）：展开打分表单，提交 POST /api/scores（计入 F）
const scorePanelOpen = reactive({})
const scoreForm = reactive({}) // {projectId: {projectTemplateItemId: value}}
const scoreLoading = reactive({})
const scoreSubmitting = reactive({})
const scoreAttempted = reactive({}) // 提交过一次后对非法输入标红

// 沙箱启停/删除/关闭评分 防连点
const runBusy = reactive({})
const stopBusy = reactive({})
const deleteBusy = ref(false)
const closeBusy = ref(false)

// v-model.number 输入非法内容会得到 ''：统一用 typeof 收紧判断
const invalidScore = (v) => typeof v !== 'number' || Number.isNaN(v) || v < 0 || v > 100

onMounted(async () => {
  await reload()
  // 与学生端实时同步：每 10s 轮询项目状态（教师开关评分、截止时间自动结束）
  pollTimer = setInterval(() => {
    if (!store.loaded) return
    store.refresh().catch(() => {})
  }, 10000)
})
onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
})
let pollTimer = null

// 初始加载失败（如后端未启动）给出错误态 + 重试，避免 unhandled rejection 进 console
const loadError = ref('')
async function reload() {
  loadError.value = ''
  try {
    if (!store.loaded) await store.load()
  } catch (e) {
    loadError.value = e.message || '加载失败，请确认后端服务已启动（:8180）'
  }
}

const selectedTemplate = computed(() =>
  store.templates.find((t) => t.id === importForm.templateId) || null,
)
const weightSum = computed(() => {
  if (!selectedTemplate.value) return 0
  return selectedTemplate.value.items.reduce((a, item) => a + (weightForm[item.id] || 0), 0)
})

const fmtF = (f) => (f == null ? '—' : f.toFixed(1))
const runUrl = (id) => `/api/projects/${id}/run/`
// 输入即钳位到 0~100：min/max 属性只约束步进按钮，手输超界仍放行，这里兜底修正
function clampInput(form, itemId) {
  const v = form[itemId]
  if (typeof v !== 'number' || Number.isNaN(v)) return
  form[itemId] = Math.min(100, Math.max(0, v))
}
// 有源码（runnable）且已发布的项目才显示"运行测试"；v1.15 起 Git 导入项目 runnable=false（远程仓库在线运行）
const canRun = (p) =>
  p.runnable !== false &&
  (p.status === 'PENDING' || p.status === 'SCORING' || p.status === 'FINISHED' || p.builtin)
// Git 导入项目的远程仓库跳转（https 地址才可点；内置项目 builtin:// 不展示）
const repoLink = (p) => (/^https?:\/\//.test(p.repoUrl || '') ? p.repoUrl : '')

function openImport() {
  importForm.repoUrl = ''
  importForm.title = ''
  importForm.description = ''
  importForm.demoUrl = ''
  importForm.templateId = null
  Object.keys(weightForm).forEach((k) => delete weightForm[k])
  showImport.value = true
}
function onTemplateChange() {
  Object.keys(weightForm).forEach((k) => delete weightForm[k])
  if (selectedTemplate.value) {
    selectedTemplate.value.items.forEach((item) => {
      weightForm[item.id] = item.weight
    })
  }
}
async function doImport() {
  // 标题/描述选填：留空时后端自动取仓库名与 README 简介
  importErrors.repoUrl = ''
  importErrors.templateId = ''
  importErrors.demoUrl = ''
  importErrors.weights = ''
  if (!importForm.repoUrl) {
    importErrors.repoUrl = '仓库地址必填'
  } else if (
    !/^(https?:\/\/|git@|[\w./~-]+\/|\/|\.\/|~\/)/.test(importForm.repoUrl)
  ) {
    importErrors.repoUrl = '格式不正确：应为 https://…、git@… 或本地路径'
  }
  if (!importForm.templateId) {
    importErrors.templateId = '请选择评分模板'
  }
  if (importForm.demoUrl && !/^https?:\/\//.test(importForm.demoUrl)) {
    importErrors.demoUrl = '演示链接须以 http:// 或 https:// 开头'
  }
  const custom = selectedTemplate.value && selectedTemplate.value.items.some((item) => weightForm[item.id] !== item.weight)
  if (custom) {
    const allValid = selectedTemplate.value.items.every(
      (item) => typeof weightForm[item.id] === 'number' && weightForm[item.id] >= 0 && weightForm[item.id] <= 100,
    )
    if (!allValid || weightSum.value !== 100) {
      importErrors.weights = !allValid
        ? '每个维度权重需为 0~100 的数字'
        : `权重合计必须等于 100%（当前 ${weightSum.value}%）`
    }
  }
  if (importErrors.repoUrl || importErrors.templateId || importErrors.demoUrl || importErrors.weights) {
    toast('请按提示修正表单后再提交', 'error')
    return
  }
  const weights = custom
    ? selectedTemplate.value.items.map((item) => ({
        templateItemId: item.id,
        weight: weightForm[item.id],
      }))
    : null
  importing.value = true
  try {
    const p = await store.importProject({
      repoUrl: importForm.repoUrl,
      title: importForm.title,
      description: importForm.description,
      demoUrl: importForm.demoUrl,
      templateId: importForm.templateId,
      weights,
    })
    // v1.12：识别不出可运行栈（移动端/桌面/游戏等）也导入成功，仅隐藏运行入口
    toast(
      p.runCommand
        ? `导入成功（技术栈已识别：${p.runCommand}）`
        : '导入成功：未识别出可运行技术栈（移动端/桌面类），运行入口已隐藏，建议补充演示材料链接',
    )
    showImport.value = false
  } catch (e) {
    toast(e.message || '导入失败', 'error')
  } finally {
    importing.value = false
  }
}

// ---------- 编辑项目资料（标题/描述/演示链接） ----------
const editing = ref(null) // Project
const editForm = reactive({ title: '', description: '', demoUrl: '' })
const editSubmitting = ref(false)
const editErrors = reactive({ title: '', demoUrl: '' })
function openEdit(p) {
  editing.value = p
  editForm.title = p.title
  editForm.description = p.description || ''
  editForm.demoUrl = p.demoUrl || ''
}
async function doEdit() {
  if (editSubmitting.value) return
  editErrors.title = ''
  editErrors.demoUrl = ''
  if (!editForm.title) {
    editErrors.title = '标题不能为空'
  }
  if (editForm.demoUrl && !/^https?:\/\//.test(editForm.demoUrl)) {
    editErrors.demoUrl = '演示链接须以 http:// 或 https:// 开头'
  }
  if (editErrors.title || editErrors.demoUrl) {
    toast('请按提示修正表单后再提交', 'error')
    return
  }
  editSubmitting.value = true
  try {
    await store.updateProject(editing.value.id, { ...editForm })
    toast('项目资料已更新')
    editing.value = null
  } catch (e) {
    toast(e.message || '保存失败', 'error')
  } finally {
    editSubmitting.value = false
  }
}

function openReview(p) {
  reviewing.value = p
  reviewNote.value = p.reviewNote || ''
  Object.keys(reviewForm).forEach((k) => delete reviewForm[k])
  p.templateItems.forEach((item) => {
    reviewForm[item.id] = null
  })
}
async function doReview() {
  if (reviewSubmitting.value) return
  const p = reviewing.value
  const items = p.templateItems.map((item) => ({
    projectTemplateItemId: item.id,
    value: reviewForm[item.id],
  }))
  // v-model.number 输入非法内容会得到 ''（空字符串绕过 == null 判断），必须 typeof 收紧
  if (items.some((it) => invalidScore(it.value))) {
    reviewAttempted.value = true
    toast('每个维度都需在 0~100 之间打分', 'error')
    return
  }
  reviewSubmitting.value = true
  try {
    const updated = await store.reviewProject(p.id, items, reviewNote.value)
    toast(updated.status === 'PENDING' ? '评测通过，已发布到测试列表' : '评测未达标，已驳回（可重评）')
    reviewing.value = null
  } catch (e) {
    toast(e.message || '评测失败', 'error')
  } finally {
    reviewSubmitting.value = false
  }
}

async function onOpen(p) {
  opening.value = p
  openForm.mode = 'deadline'
  openForm.deadline = ''
}
const opening = ref(null) // Project
const openForm = reactive({ mode: 'deadline', deadline: '' })
const nowText = computed(() => {
  const d = new Date()
  const p2 = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p2(d.getMonth() + 1)}-${p2(d.getDate())} ${p2(d.getHours())}:${p2(d.getMinutes())}`
})
async function doOpen() {
  const p = opening.value
  let deadline = null
  if (openForm.mode === 'deadline') {
    if (!openForm.deadline) {
      toast('请设置评分截止时间', 'error')
      return
    }
    if (new Date(openForm.deadline) <= new Date()) {
      toast('截止时间必须晚于当前时间', 'error')
      return
    }
    deadline = openForm.deadline
  }
  try {
    await store.openScoring(p.id, deadline)
    toast(deadline ? '已开启评分，截止 ' + deadline.replace('T', ' ') : '已开启评分（不限时）')
    opening.value = null
  } catch (e) {
    toast(e.message || '开启失败', 'error')
  }
}
// 后端 LocalDateTime 带微秒，页面只展示到分钟（YYYY-MM-DD HH:mm）
const fmtDeadline = (s) => (s ? String(s).replace('T', ' ').slice(0, 16) : '')
function onClose(p) {
  closing.value = { id: p.id, title: p.title }
}
const closing = ref(null)
async function doClose() {
  // 无 try/catch 时接口失败会卡住确认弹窗且抛 unhandled rejection
  if (closeBusy.value) return
  closeBusy.value = true
  try {
    await store.closeScoring(closing.value.id)
    toast('已关闭评分，F 已冻结并计算学生准确度')
  } catch (e) {
    toast(e.message || '关闭失败', 'error')
  } finally {
    closeBusy.value = false
    closing.value = null
  }
}

async function onRun(p) {
  if (runBusy[p.id] || p.runStatus === 'STARTING') return
  runBusy[p.id] = true
  try {
    const updated = await store.runProject(p.id)
    toast(
      updated.runStatus === 'RUNNING'
        ? '沙箱已启动，可点击“打开沙箱”进入项目'
        : '沙箱启动中，请稍后刷新',
    )
  } catch (e) {
    toast(e.message || '启动失败', 'error')
  } finally {
    runBusy[p.id] = false
  }
}
function onStop(p) {
  stopping.value = { id: p.id, title: p.title }
}
async function doStop() {
  // 无 try/catch 时接口失败会卡住确认弹窗且抛 unhandled rejection
  const id = stopping.value.id
  stopBusy[id] = true
  try {
    await store.stopProject(id)
    toast('沙箱已回收')
  } catch (e) {
    toast(e.message || '回收失败', 'error')
  } finally {
    stopBusy[id] = false
    stopping.value = null
  }
}

// ---------- 删除项目（非内置） ----------
const deleting = ref(null) // Project
function onDelete(p) {
  deleting.value = p
}
async function doDelete() {
  if (deleteBusy.value) return
  deleteBusy.value = true
  try {
    await store.deleteProject(deleting.value.id)
    toast('项目及关联资源已删除')
  } catch (e) {
    toast(e.message || '删除失败', 'error')
  } finally {
    deleteBusy.value = false
    deleting.value = null
  }
}

// ---------- 教师参与评分 ----------
async function toggleScorePanel(p) {
  const open = !scorePanelOpen[p.id]
  scorePanelOpen[p.id] = open
  if (open) await prefillScore(p)
}
async function prefillScore(p) {
  scoreLoading[p.id] = true
  try {
    await store.ensureMyScoreOfProject(p.id)
    const mine = store.myItemsOf(p.id)
    if (!scoreForm[p.id]) scoreForm[p.id] = {}
    p.templateItems.forEach((item) => {
      const found = mine?.find((m) => m.dimensionName === item.dimensionName)
      scoreForm[p.id][item.id] = found ? found.value : null
    })
  } finally {
    scoreLoading[p.id] = false
  }
}
async function doScore(p) {
  const items = p.templateItems.map((item) => ({
    projectTemplateItemId: item.id,
    value: scoreForm[p.id][item.id],
  }))
  if (items.some((it) => invalidScore(it.value))) {
    scoreAttempted[p.id] = true
    toast('每个维度都需在 0~100 之间打分', 'error')
    return
  }
  scoreSubmitting[p.id] = true
  try {
    await store.submitScore({ projectId: p.id, items })
    toast('打分成功')
  } catch (e) {
    toast(e.message || '提交失败', 'error')
  } finally {
    scoreSubmitting[p.id] = false
  }
}
</script>

<style scoped>
.toolbar { margin-bottom: 14px; display: flex; align-items: center; gap: 12px; }
.hint { font-size: 13px; }
.badge {
  display: inline-block; margin-left: 6px; padding: 1px 6px; border-radius: 4px;
  background: #EDE9FE; color: #6D28D9; font-size: 11px;
}
.desc-cell { max-width: 300px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.demo-link { margin-left: 6px; font-size: 12px; color: var(--primary); text-decoration: none; }
.ops { display: flex; gap: 6px; flex-wrap: wrap; }
.link { color: var(--primary); text-decoration: none; }
.sandbox-link { margin-top: 4px; }
.deadline-hint { font-size: 12px; color: var(--text-light); margin-top: 2px; }
.modal-mask { position: fixed; inset: 0; background: rgba(0,0,0,.35); display: flex; align-items: center; justify-content: center; z-index: 999; }
.modal-card { width: 440px; background: #fff; border-radius: 12px; padding: 20px; max-height: 86vh; overflow: auto; }
.modal-card.wide { width: 560px; }
.modal-title { font-size: 16px; font-weight: 600; margin-bottom: 14px; }
.field { margin-bottom: 12px; }
.field label { display: block; font-size: 13px; color: var(--text-light); margin-bottom: 6px; }
.modal-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 16px; }
.weight-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 16px; }
.weight-row { display: flex; align-items: center; gap: 6px; }
.weight-name { flex: 1; font-size: 13px; }
.weight-input { width: 80px; }
.mode-row { display: flex; flex-direction: column; gap: 8px; }
.radio-line { display: flex; align-items: center; gap: 6px; font-size: 14px; cursor: pointer; }
.weight-sum { margin-top: 8px; font-size: 12px; }
.score-actions { display: flex; align-items: center; gap: 12px; margin-top: 10px; }
.score-box { margin-top: 6px; padding: 12px 14px; background: #F9FAFB; border-radius: 8px; }
.score-title { font-size: 14px; font-weight: 600; margin-bottom: 10px; }
.dim-row { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.dim-name { flex: 1; font-size: 14px; }
.dim-input { width: 120px; }
.owner-cell { white-space: nowrap; font-size: 13px; }
.owner-cell .badge { margin-left: 4px; }
.review-row { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.review-name { flex: 1; font-size: 13px; }
.score-input { width: 110px; }

/* 响应式：窄屏弹窗不超屏、权重编辑单列、操作按钮换行 */
@media (max-width: 1024px) {
  .modal-card { width: 400px; max-width: calc(100vw - 24px); padding: 16px; }
  .modal-card.wide { width: 480px; }
  .weight-grid { grid-template-columns: 1fr; }
  .dim-row, .review-row { flex-wrap: wrap; }
  .dim-input { width: 110px; }
  .desc-cell { max-width: 180px; }
}
</style>
