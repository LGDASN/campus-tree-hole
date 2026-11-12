import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('@/utils/request', () => ({
  default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() },
}))

import request from '@/utils/request'
import {
  createPost,
  updatePost,
  deletePost,
  getPosts,
  getPostDetail,
  searchPosts,
  createComment,
  getComments,
  deleteComment,
  toggleLike,
  toggleFavorite,
} from './post'

describe('api/post', () => {
  beforeEach(() => vi.clearAllMocks())

  it('createPost 走 POST /posts', async () => {
    await createPost({ content: 'x' })
    expect(request.post).toHaveBeenCalledWith('/posts', { content: 'x' })
  })

  it('updatePost 走 PUT /posts/{id}', async () => {
    await updatePost(7, { content: 'y' })
    expect(request.put).toHaveBeenCalledWith('/posts/7', { content: 'y' })
  })

  it('deletePost 走 DELETE /posts/{id}', async () => {
    await deletePost(7)
    expect(request.delete).toHaveBeenCalledWith('/posts/7')
  })

  it('getPosts 参数进 params', async () => {
    await getPosts({ cursor: 1, size: 10 })
    expect(request.get).toHaveBeenCalledWith('/posts', { params: { cursor: 1, size: 10 } })
  })

  it('getPostDetail 路径含 id', async () => {
    await getPostDetail(7, {})
    expect(request.get).toHaveBeenCalledWith('/posts/7', { params: {} })
  })

  it('searchPosts 走 /posts/search', async () => {
    await searchPosts({ keyword: '期末' })
    expect(request.get).toHaveBeenCalledWith('/posts/search', { params: { keyword: '期末' } })
  })

  it('createComment 走 POST /posts/{id}/comments', async () => {
    await createComment(7, { content: 'c' })
    expect(request.post).toHaveBeenCalledWith('/posts/7/comments', { content: 'c' })
  })

  it('getComments 参数进 params', async () => {
    await getComments(7, { cursor: 1 })
    expect(request.get).toHaveBeenCalledWith('/posts/7/comments', { params: { cursor: 1 } })
  })

  it('deleteComment 走 DELETE /comments/{id}(路径不带 /posts)', async () => {
    await deleteComment(9)
    expect(request.delete).toHaveBeenCalledWith('/comments/9')
  })

  it('toggleLike 默认点赞、cancel=true 取消(契约 3.5.4 带 {cancel} 请求体)', async () => {
    await toggleLike(7)
    expect(request.post).toHaveBeenCalledWith('/posts/7/like', { cancel: false })
    await toggleLike(7, true)
    expect(request.post).toHaveBeenCalledWith('/posts/7/like', { cancel: true })
  })

  it('toggleFavorite 默认收藏、cancel=true 取消(契约 3.5.5)', async () => {
    await toggleFavorite(7)
    expect(request.post).toHaveBeenCalledWith('/posts/7/favorite', { cancel: false })
    await toggleFavorite(7, true)
    expect(request.post).toHaveBeenCalledWith('/posts/7/favorite', { cancel: true })
  })
})
