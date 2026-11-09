import { describe, expect, it } from 'vitest'
import { filterPosts, matchWords, paginateByIdDesc } from './helpers'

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

describe('mock/helpers matchWords', () => {
  const words = [
    { wordId: 1, word: '废物', matchType: 'contains', category: 'abuse', action: 'intercept' },
    { wordId: 2, word: '约炮', matchType: 'contains', category: 'porn', action: 'reject' },
    { wordId: 3, word: '加微信', matchType: 'contains', category: 'ad', action: 'replace' },
    { wordId: 4, word: '傻子', matchType: 'contains', category: 'abuse', action: 'log' },
  ]

  it('命中多词取最严重动作(reject > intercept > replace > log)', () => {
    const r = matchWords('废物 约炮 加微信 傻子', words)
    expect(r.action).toBe('reject')
    expect(r.matches.map((m) => m.word)).toContain('废物')
  })

  it('无命中返回 action=null', () => {
    expect(matchWords('今天天气不错', words).action).toBe(null)
  })

  it('replace 给出打码后文本', () => {
    const r = matchWords('一起复习,加微信聊聊', words)
    expect(r.action).toBe('replace')
    expect(r.replacedText).toBe('一起复习,***聊聊')
  })

  it('enabled=false 的词不参与', () => {
    const disabled = [{ wordId: 9, word: '约炮', matchType: 'contains', category: 'porn', action: 'reject', enabled: false }]
    expect(matchWords('约炮', disabled).action).toBe(null)
  })
})
