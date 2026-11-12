import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import { getSchools, getAdminSchools, createSchool, updateSchoolStatus } from './school'

describe('api/school', () => {
  beforeEach(() => vi.clearAllMocks())

  it('getSchools 请求公开学校列表', async () => {
    await getSchools()
    expect(request.get).toHaveBeenCalledWith('/schools')
  })

  it('getAdminSchools 请求管理端全量列表', async () => {
    await getAdminSchools()
    expect(request.get).toHaveBeenCalledWith('/admin/schools')
  })

  it('createSchool 携带 name 与 reason', async () => {
    const data = { name: '演示大学', reason: '新增' }
    await createSchool(data)
    expect(request.post).toHaveBeenCalledWith('/admin/schools', data)
  })

  it('updateSchoolStatus 走 PUT 且路径含 id', async () => {
    const data = { enabled: false, reason: '本学期不再招生' }
    await updateSchoolStatus(5, data)
    expect(request.put).toHaveBeenCalledWith('/admin/schools/5/status', data)
  })
})
