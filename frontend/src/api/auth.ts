import { api } from './http'
import type {
  Member,
  NotificationSetting,
  OnboardingRequest,
  ProfileRequest,
  TokenResponse,
} from './types'

export const authApi = {
  kakaoLogin: (code: string) => api.post<TokenResponse>('/auth/kakao', { code }),
  /** local 프로필 전용 (docs/service-design.md 2-4) */
  devLogin: (memberId: number) => api.post<TokenResponse>('/auth/dev-login', { memberId }),
  refresh: () => api.post<TokenResponse>('/auth/refresh'),
  logout: () => api.post<void>('/auth/logout'),
}

export const memberApi = {
  me: () => api.get<Member>('/members/me'),
  onboarding: (request: OnboardingRequest) => api.post<Member>('/members/me/onboarding', request),
  updateProfile: (request: ProfileRequest) => api.patch<Member>('/members/me', request),
  notificationSetting: () => api.get<NotificationSetting>('/members/me/notification-setting'),
  updateNotificationSetting: (setting: NotificationSetting) =>
    api.put<NotificationSetting>('/members/me/notification-setting', setting),
  /** 탈퇴. 응답에서 Refresh 쿠키도 지워진다 */
  withdraw: () => api.delete<void>('/members/me'),
}
