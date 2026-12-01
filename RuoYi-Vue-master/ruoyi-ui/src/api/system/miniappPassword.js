import request from '@/utils/request'
export function listPasswordUsers(params) { return request({ url: '/system/miniappPassword/users', method: 'get', params }) }
export function resetMiniappPassword(userId, newPassword) { return request({ url: '/system/miniappPassword/users/' + userId, method: 'put', data: { newPassword } }) }
