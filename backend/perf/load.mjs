// 서비스 API 응답 시간 측정 (Node 18+, 외부 라이브러리 없음)
// 사용: node load.mjs [baseUrl] [동시 요청 수] [시나리오당 요청 수]
//   예: node load.mjs http://localhost:8090 1 200   → 한 명씩 순서대로 (지연 시간)
//       node load.mjs http://localhost:8090 20 1000 → 20명이 동시에 (부하)
// 일부만: ONLY=데이터 기준일 node load.mjs ... (이름에 들어간 글자로 거른다)
// 회원 1번은 관리자, 2~50번은 일반 회원 (perf_seed.sql). 요청마다 회원을 돌려 가며 쓴다
const base = process.argv[2] ?? 'http://localhost:8090'
const concurrency = Number(process.argv[3] ?? 1)
const total = Number(process.argv[4] ?? 200)
const WARMUP = 50
const MEMBERS = 50
const TARGETS = 249

const corp = (i) => String(90000000 + ((i * 37) % TARGETS)).padStart(8, '0')
const SCENARIOS = [
  ['기업 목록 (기본: 점수순)', () => '/api/companies?page=0&size=20'],
  ['기업 목록 (등급·시장 필터)', () => '/api/companies?grade=DANGER&grade=CAUTION&market=KOSDAQ&size=20'],
  ['기업 목록 (이름 검색)', (i) => `/api/companies?keyword=${encodeURIComponent(['화학', '한국', '바이오', '대성'][i % 4])}&size=20`],
  ['기업 목록 (담당 기업)', () => '/api/companies?mine=true&size=20'],
  ['기업 목록 (뒤쪽 페이지)', () => '/api/companies?sort=NAME&page=12&size=20'],
  ['기업 상세', (i) => `/api/companies/${corp(i)}`],
  ['기업 추이 (12개월)', (i) => `/api/companies/${corp(i)}/trend?months=12`],
  ['기업 추이 (84개월, 최대)', (i) => `/api/companies/${corp(i)}/trend?months=84`],
  ['대시보드', () => '/api/dashboard'],
  ['알림 목록', () => '/api/notifications?page=0&size=20'],
  ['안 읽은 알림 수', () => '/api/notifications/unread-count'],
  ['데이터 기준일', () => '/api/system/status'],
  ['검수 대기 목록 (관리자)', () => '/api/admin/disclosures/needs-review?page=0&size=20', true],
  ['배치 Job 현황 (관리자)', () => '/api/admin/batch/jobs', true],
]

async function login(memberId) {
  const res = await fetch(`${base}/api/auth/dev-login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ memberId }),
  })
  if (!res.ok) throw new Error(`로그인 실패 ${memberId}: ${res.status}`)
  return (await res.json()).data.accessToken
}

const tokens = []
for (let m = 1; m <= MEMBERS; m++) tokens.push(await login(m))

async function call(path, token) {
  const start = performance.now()
  const res = await fetch(base + path, { headers: { Authorization: `Bearer ${token}` } })
  await res.arrayBuffer()
  if (res.status !== 200) throw new Error(`${path} → ${res.status}`)
  return performance.now() - start
}

async function run(name, path, adminOnly) {
  const tokenFor = (i) => (adminOnly ? tokens[0] : tokens[1 + (i % (MEMBERS - 1))])
  for (let i = 0; i < WARMUP; i++) await call(path(i), tokenFor(i))   // JIT·커넥션 풀 데우기
  const times = []
  let next = 0
  const started = performance.now()
  await Promise.all(
    Array.from({ length: concurrency }, async () => {
      while (next < total) {
        const i = next++
        times.push(await call(path(i), tokenFor(i)))
      }
    }),
  )
  const elapsed = (performance.now() - started) / 1000
  times.sort((a, b) => a - b)
  const pct = (p) => times[Math.min(times.length - 1, Math.ceil((p / 100) * times.length) - 1)]
  return { name, p50: pct(50), p95: pct(95), p99: pct(99), max: times.at(-1), rps: total / elapsed }
}

console.log(`대상 ${base}, 동시 ${concurrency}, 시나리오당 ${total}건 (워밍업 ${WARMUP}건 제외)`)
console.log('| API | p50 (ms) | p95 (ms) | p99 (ms) | 최대 (ms) | 처리량 (건/초) |')
console.log('|---|---:|---:|---:|---:|---:|')
for (const [name, path, adminOnly] of SCENARIOS.filter(([n]) => !process.env.ONLY || n.includes(process.env.ONLY))) {
  const r = await run(name, path, adminOnly)
  const f = (v) => v.toFixed(1)
  console.log(`| ${r.name} | ${f(r.p50)} | ${f(r.p95)} | ${f(r.p99)} | ${f(r.max)} | ${r.rps.toFixed(0)} |`)
}
