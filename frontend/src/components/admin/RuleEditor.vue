<script setup lang="ts">
import { computed, ref } from 'vue'

import {
  adminApi,
  FILER_CONDITION_LABELS,
  FILER_CONDITIONS,
  parseKeywords,
  type Rule,
  type RulePreview,
  type RuleRequest,
} from '@/api/admin'
import { toApiError } from '@/api/http'
import { EVENT_TYPES, SEVERITIES } from '@/api/types'
import { EVENT_TYPE_LABELS, SEVERITY_LABELS } from '@/constants/labels'
import { dartUrl } from '@/views/companyDetail'

/** 분류 규칙 추가·수정 (F214). 저장하기 전에 최근 1년 공시로 미리 볼 수 있다 */
const props = defineProps<{ rule: Rule | null }>()
const emit = defineEmits<{ saved: [rule: Rule]; cancel: [] }>()

const name = ref(props.rule?.name ?? '')
const include = ref(props.rule?.includeKeywords.join(', ') ?? '')
const exclude = ref(props.rule?.excludeKeywords.join(', ') ?? '')
const filerCondition = ref(props.rule?.filerCondition ?? 'ANY')
const eventType = ref(props.rule?.eventType ?? EVENT_TYPES[0])
const severity = ref(props.rule?.severity ?? 'MEDIUM')
const priority = ref(props.rule?.priority ?? 30)
const enabled = ref(props.rule?.enabled ?? true)

const saving = ref(false)
const previewing = ref(false)
const errorMessage = ref<string | null>(null)
const preview = ref<RulePreview | null>(null)

const request = computed<RuleRequest>(() => ({
  name: name.value,
  includeKeywords: parseKeywords(include.value),
  excludeKeywords: parseKeywords(exclude.value),
  filerCondition: filerCondition.value,
  eventType: eventType.value,
  severity: severity.value,
  priority: Number(priority.value),
  enabled: enabled.value,
}))

async function runPreview() {
  previewing.value = true
  errorMessage.value = null
  try {
    preview.value = await adminApi.previewRule(request.value)
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    previewing.value = false
  }
}

async function save() {
  saving.value = true
  errorMessage.value = null
  try {
    const saved = props.rule
      ? await adminApi.updateRule(props.rule.id, request.value)
      : await adminApi.createRule(request.value)
    emit('saved', saved)
  } catch (error) {
    errorMessage.value = toApiError(error).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <form class="card editor" @submit.prevent="save">
    <h2>{{ rule ? `규칙 수정 · #${rule.id}` : '규칙 추가' }}</h2>
    <div class="grid">
      <label class="field wide">
        <span>이름</span>
        <input v-model="name" type="text" maxlength="100" required placeholder="예: 횡령·배임" />
      </label>
      <label class="field wide">
        <span>포함 키워드 <small class="muted">모두 들어 있어야 일치 · 쉼표로 구분</small></span>
        <input v-model="include" type="text" required placeholder="예: 횡령배임, 혐의발생" />
      </label>
      <label class="field wide">
        <span>제외 키워드 <small class="muted">하나라도 있으면 불일치 · 쉼표로 구분</small></span>
        <input v-model="exclude" type="text" placeholder="예: 종속회사, 자회사" />
      </label>
      <label class="field">
        <span>이벤트 유형</span>
        <select v-model="eventType">
          <option v-for="t in EVENT_TYPES" :key="t" :value="t">{{ EVENT_TYPE_LABELS[t] }}</option>
        </select>
      </label>
      <label class="field">
        <span>심각도</span>
        <select v-model="severity">
          <option v-for="s in SEVERITIES" :key="s" :value="s">{{ SEVERITY_LABELS[s] }}</option>
        </select>
      </label>
      <label class="field">
        <span>제출인</span>
        <select v-model="filerCondition">
          <option v-for="f in FILER_CONDITIONS" :key="f" :value="f">
            {{ FILER_CONDITION_LABELS[f] }}
          </option>
        </select>
      </label>
      <label class="field">
        <span>우선순위 <small class="muted">0~1000, 클수록 먼저</small></span>
        <input v-model.number="priority" type="number" min="0" max="1000" required />
      </label>
      <label class="check">
        <input v-model="enabled" type="checkbox" />
        사용
      </label>
    </div>
    <p class="muted hint">
      공백과 가운뎃점은 지우고 비교합니다 (횡령ㆍ배임 = 횡령 배임 = 횡령배임). 저장하면 다음
      분류부터 쓰이고, 지난 공시에 반영하려면 재분류를 실행하세요.
    </p>
    <p v-if="errorMessage" class="error-text" role="alert">{{ errorMessage }}</p>
    <div class="actions">
      <button type="button" class="btn" :disabled="previewing" @click="runPreview">
        {{ previewing ? '확인 중…' : '최근 1년 공시로 미리 보기' }}
      </button>
      <span class="spacer"></span>
      <button type="button" class="btn" @click="emit('cancel')">취소</button>
      <button type="submit" class="btn btn-primary" :disabled="saving">
        {{ saving ? '저장 중…' : '저장' }}
      </button>
    </div>

    <section v-if="preview" class="preview" aria-live="polite">
      <h3>
        {{ preview.since }} 이후 공시 {{ preview.scanned.toLocaleString() }}건 중
        <strong>{{ preview.matched.toLocaleString() }}건</strong>이 이 규칙에 걸려요
      </h3>
      <p class="muted">
        다른 규칙과의 우선순위는 따지지 않았어요. 오른쪽은 지금 분류된 유형입니다.
      </p>
      <ul v-if="preview.samples.length">
        <li v-for="s in preview.samples" :key="s.rceptNo">
          <span class="muted">{{ s.rceptDate }}</span>
          <span>{{ s.corpName ?? s.corpCode }}</span>
          <a :href="dartUrl(s.rceptNo)" target="_blank" rel="noopener noreferrer">{{ s.title }}</a>
          <span class="current" :class="{ none: !s.currentEventType }">
            {{ s.currentEventType ? EVENT_TYPE_LABELS[s.currentEventType] : '이벤트 아님' }}
          </span>
        </li>
      </ul>
      <p v-if="preview.matched > preview.samples.length" class="muted">
        최근 {{ preview.samples.length }}건만 보여 줘요.
      </p>
    </section>
  </form>
</template>

<style scoped>
.editor {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

h2,
h3,
.hint {
  margin: 0;
}

h2 {
  font-size: 17px;
}

h3 {
  font-size: 15px;
  font-weight: 400;
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: var(--space-3);
}

.wide {
  grid-column: 1 / -1;
}

.field select {
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  background: var(--color-surface);
}

.check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  align-self: end;
  padding-bottom: var(--space-2);
}

.hint {
  font-size: 13px;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.spacer {
  flex: 1;
}

.preview {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--color-border);
}

.preview p {
  margin: 0;
  font-size: 13px;
}

.preview ul {
  max-height: 320px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  list-style: none;
  font-size: 14px;
}

.preview li {
  display: grid;
  grid-template-columns: 90px 140px 1fr auto;
  gap: var(--space-2);
  padding: var(--space-1) 0;
  border-bottom: 1px solid var(--color-border);
}

.current {
  white-space: nowrap;
}

.current.none {
  color: var(--color-text-muted);
}

@media (max-width: 700px) {
  .preview li {
    grid-template-columns: 1fr auto;
  }
}
</style>
