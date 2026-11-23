import request from '@/utils/request'

// 公开配置（无需登录）：发布页需要知道管理员配置了哪些 TTL 档位
// ⭐ 让「参数配置」真正作用到用户端 —— 管理端增删档位后，发布页刷新即生效
export function getPublicConfig() {
  return request.get('/config/public')
}
