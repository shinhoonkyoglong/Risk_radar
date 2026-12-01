// Refresh 토큰은 쓸 때마다 바뀌고, 이미 쓴 토큰이 다시 오면 서버가 탈취로 보고 모든 토큰을 폐기한다
// (docs/service-design.md 2-2). 탭 여러 개가 동시에 재발급을 부르면 멀쩡한 사용자가 로그아웃되므로
// Web Locks로 브라우저 전체에서 한 번에 하나만 재발급하게 한다. 뒤 탭은 앞 탭이 받은 새 쿠키로 요청한다.

const LOCK_NAME = 'riskradar-auth-refresh'

export function withRefreshLock<T>(task: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && 'locks' in navigator && navigator.locks) {
    return navigator.locks.request(LOCK_NAME, task)
  }
  return task()
}
