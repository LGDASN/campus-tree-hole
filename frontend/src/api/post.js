import request from '@/utils/request'

// 帖子（接口文档 3.4）与评论/互动（3.5）—— 阶段三消费，按文档任务 9 本阶段建齐
export function createPost(data) {
  return request.post('/posts', data)
}

export function updatePost(id, data) {
  return request.put(`/posts/${id}`, data)
}

export function deletePost(id) {
  return request.delete(`/posts/${id}`)
}

export function getPosts(params) {
  return request.get('/posts', { params })
}

export function getPostDetail(id, params) {
  return request.get(`/posts/${id}`, { params })
}

export function searchPosts(params) {
  return request.get('/posts/search', { params })
}

export function createComment(postId, data) {
  return request.post(`/posts/${postId}/comments`, data)
}

export function getComments(postId, params) {
  return request.get(`/posts/${postId}/comments`, { params })
}

export function deleteComment(id) {
  return request.delete(`/comments/${id}`)
}

export function toggleLike(postId, cancel = false) {
  return request.post(`/posts/${postId}/like`, { cancel })
}

export function toggleFavorite(postId, cancel = false) {
  return request.post(`/posts/${postId}/favorite`, { cancel })
}
