import { describe, expect, it } from 'vitest'
import { filterPosts, paginateByIdDesc } from './helpers'

const posts = [
  { postId: 5, id: 5, content: '期末周好累', emotionTag: 'anxious', school: '演示大学', status: 'published' },
  { postId: 4, id: 4, content: '图书馆几点关门', emotionTag: 'help', school: '演示大学', status: 'published' },
  { postId: 3, id: 3, content: '今天食堂真好吃', emotionTag: 'happy', school: '其他大学', status: 'published' },
  { postId: 2, id: 2, content: '有人一起自习吗', emotionTag: 'none', school: '演示大学', status: 'published' },
  { postId: 1, id: 1, content: '又是焦虑的一天', emotionTag: 'anxious', school: '演示大学', status: 'pending' },
]

describe('mock/helpers', () => {
  it('paginateByIdDesc 按 id 倒序、游标续页、hasMore 判断正确', () => {
    const p1 = paginateByIdDesc(posts, null, 2)
    expect(p1.list.map((p) => p.postId)).toEqual([5, 4])
    expect(p1.hasMore).toBe(true)
    expect(p1.nextCursor).toBe(4)

    const p2 = paginateByIdDesc(posts, 4, 2)
    expect(p2.list.map((p) => p.postId)).toEqual([3, 2])
    expect(p2.nextCursor).toBe(2)

    const p3 = paginateByIdDesc(posts, 2, 2)
    expect(p3.list.map((p) => p.postId)).toEqual([1])
    expect(p3.hasMore).toBe(false)
    expect(p3.nextCursor).toBe(null)
  })

  it('filterPosts 学校围墙 + 情绪标签 + 关键词', () => {
    const bySchool = filterPosts(posts, { school: '演示大学' })
    expect(bySchool.map((p) => p.postId)).toEqual([5, 4, 2])

    const byEmotion = filterPosts(posts, { school: '演示大学', emotionTag: 'anxious' })
    expect(byEmotion.map((p) => p.postId)).toEqual([5])

    const byKeyword = filterPosts(posts, { school: '演示大学', keyword: '食堂' })
    // 契约 3.4.6:搜索结果也走校园围墙 —— 含「食堂」的帖子属于其他大学,应被围墙滤掉
    expect(byKeyword.map((p) => p.postId)).toEqual([])

    const byKeywordInSchool = filterPosts(posts, { school: '演示大学', keyword: '图书馆' })
    expect(byKeywordInSchool.map((p) => p.postId)).toEqual([4])
  })

  it('filterPosts 只返回 published(四层过滤链:pending/blocked 不进公开列表)', () => {
    const result = filterPosts(posts, { school: '演示大学' })
    expect(result.every((p) => p.status === 'published')).toBe(true)
    expect(result.map((p) => p.postId)).not.toContain(1) // pending 帖被滤掉
  })
})
