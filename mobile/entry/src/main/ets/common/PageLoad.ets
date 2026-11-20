import { HttpError } from '../service/HttpUtil';

/**
 * 页面加载公共工具：竞态守卫 + 错误文案归一 + 登录过期判定。
 * 供各列表 / 表单页复用，替代页面内重复的 requestSeq 与 catch 模板。
 */

/** 请求序号守卫：仅最新一次响应允许落地，防止快速刷新时旧响应覆盖新数据 */
export class LoadGuard {
  private currentSeq: number = 0;

  /** 开始一次加载，返回本次请求序号 */
  begin(): number {
    this.currentSeq += 1;
    return this.currentSeq;
  }

  /** 该序号是否已被更新的加载取代（旧响应应丢弃） */
  isStale(seq: number): boolean {
    return seq !== this.currentSeq;
  }
}

/** 错误文案归一：优先透传后端 message（与 Web 端展示策略一致） */
export function errText(e: Object, fallback: string): string {
  return e instanceof Error ? e.message : fallback;
}

/** 是否登录过期（HTTP 401）：调用方应清理登录态并回登录页 */
export function isUnauthorized(e: Object): boolean {
  return e instanceof HttpError && e.status === 401;
}
