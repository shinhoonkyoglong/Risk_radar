import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

import AppLayout from '@/layouts/AppLayout.vue'
import { authGuard } from './guard'

// 화면 목록·이동 관계: README 11장
export const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/LoginView.vue'),
    meta: { public: true, title: '로그인' },
  },
  {
    path: '/oauth/kakao',
    name: 'kakao-callback',
    component: () => import('@/views/KakaoCallbackView.vue'),
    meta: { public: true, title: '로그인 중' },
  },
  {
    path: '/onboarding',
    name: 'onboarding',
    component: () => import('@/views/OnboardingView.vue'),
    meta: { title: '추가 정보 입력' },
  },
  {
    path: '/',
    component: AppLayout,
    children: [
      {
        path: '',
        name: 'dashboard',
        component: () => import('@/views/DashboardView.vue'),
        meta: { title: '대시보드' },
      },
      {
        path: 'companies',
        name: 'companies',
        component: () => import('@/views/CompanyListView.vue'),
        meta: { title: '기업 목록' },
      },
      {
        // 기업 식별은 DART 고유번호(corp_code, 8자리 문자열)
        path: 'companies/:corpCode',
        name: 'company-detail',
        component: () => import('@/views/CompanyDetailView.vue'),
        props: true,
        meta: { title: '기업 상세' },
      },
      {
        path: 'notifications',
        name: 'notifications',
        component: () => import('@/views/NotificationListView.vue'),
        meta: { title: '알림' },
      },
      {
        path: 'reports/weekly',
        name: 'weekly-report',
        component: () => import('@/views/WeeklyReportView.vue'),
        meta: { title: '주간 리포트' },
      },
      {
        path: 'mypage',
        name: 'mypage',
        component: () => import('@/views/MyPageView.vue'),
        meta: { title: '마이페이지' },
      },
      {
        path: 'admin/rules',
        name: 'admin-rules',
        component: () => import('@/views/admin/ClassificationRuleView.vue'),
        meta: { admin: true, title: '분류 규칙' },
      },
      {
        // 배치 모니터링 화면 (신훈교 담당)
        path: 'admin/batch',
        name: 'admin-batch',
        component: () => import('@/views/admin/BatchMonitorView.vue'),
        meta: { admin: true, title: '배치 모니터링' },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('@/views/NotFoundView.vue'),
    meta: { public: true, title: '페이지 없음' },
  },
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
})

router.beforeEach(authGuard)

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} | 리스크레이더` : '리스크레이더'
})

export default router
