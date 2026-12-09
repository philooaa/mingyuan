import request from '@/utils/request'
const base = '/system/course-refunds'
export const listCourseRefunds = params => request({ url: base, params })
export const paidRefundCourses = params => request({ url: base + '/courses', params })
export const getCourseRefund = id => request({ url: base + '/' + id })
export const createCourseRefund = data => request({ url: base, method: 'post', data, headers: { repeatSubmit: false } })
export const confirmCourseRefund = (id, data) => request({ url: base + '/' + id + '/confirm', method: 'post', data, headers: { repeatSubmit: false } })
export const archiveCourseRefund = (id, data) => request({ url: base + '/' + id + '/archive', method: 'post', data, headers: { repeatSubmit: false } })
export function uploadCourseRefundEvidence(id, file) { const data = new FormData(); data.append('file', file); return request({ url: base + '/' + id + '/evidence', method: 'post', data, headers: { 'Content-Type': 'multipart/form-data', repeatSubmit: false }, timeout: 30000 }) }
export const courseRefundEvidence = (id, index) => request({ url: base + '/' + id + '/evidence/' + index, responseType: 'blob' })
