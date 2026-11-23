/**
 * 展示格式化工具：时间格式化与分值输入解析。
 * 后端 LocalDateTime 带 'T' 与微秒，页面只展示到分钟。
 */

/** 两位补零 */
export function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/** 后端 LocalDateTime 字符串 → 展示格式 YYYY-MM-DD HH:mm */
export function fmtDateTime(s?: string): string {
  return s ? String(s).replace('T', ' ').slice(0, 16) : '';
}

/** Date → 后端 LocalDateTime 请求格式（本地时区，秒级：YYYY-MM-DDTHH:mm:ss） */
export function toLocalDateTimeStr(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}` +
    `T${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}

/**
 * ForEach 键值：序列化完整数据项，任一字段变化即键值变化、触发该项重建。
 * 若用固定 id 键，刷新后数据内容已变但键未变，ForEach 会复用旧组件导致界面不更新
 * （如内部评测通过后状态已变 PENDING，卡片仍显示旧操作）。
 */
export function contentKey<T>(item: T): string {
  return JSON.stringify(item);
}

/** 解析 0~100 的整数分值输入；非法（空/非数字/越界）返回 -1 */
export function parseScoreInput(v: string): number {
  const t: string = v.trim();
  if (!/^\d{1,3}$/.test(t)) {
    return -1;
  }
  const n: number = Number(t);
  return n > 100 ? -1 : n;
}
