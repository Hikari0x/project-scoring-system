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

/**
 * 项目 F 状态提示文案——与 Web 端 Score.vue 的 fHint 逐字对齐。
 * 抽为纯函数供列表页/详情页共用，也让 ohosTest 可在无 UI 上下文时断言。
 * hasF：后端是否已下发 F（学生端 SCORING 阶段未提交时为 false）。
 */
export function fHintOf(status: string, hasF: boolean): string {
  if (status === 'PENDING') {
    return '（待开启评分）';
  }
  if (status === 'FINISHED') {
    return '（评分已结束，数值已冻结）';
  }
  return hasF ? '（评分中，实时更新）' : '（评分中，提交打分后可查看实时 F）';
}

/** F / u / 分值统一展示：null/undefined → '—'，否则保留 1 位小数（与 Web toFixed(1) 对齐） */
export function fmtScore(v?: number | null): string {
  return v === undefined || v === null ? '—' : v.toFixed(1);
}

/**
 * 学生端是否展示「前往打分」入口（v1.29）。
 * 权威判定在后端 ScoreService.submitScore（归属人自评返回 403），此处只做入口显隐，
 * 让学生看不到自己项目的打分按钮——避免点进去才被拒。与后端规则同源：status=SCORING
 * 且当前用户不是归属人时可见；publisherId 缺失时保守隐藏（宁可少显示，不显示不可用的入口）。
 */
export function canShowScoreEntry(status: string, publisherId?: number, currentUserId?: number): boolean {
  if (status !== 'SCORING') {
    return false;
  }
  if (publisherId === undefined || currentUserId === undefined) {
    return false;
  }
  return publisherId !== currentUserId;
}

/**
 * 是否展示「删除项目」入口（v1.29）。
 * 权威判定在后端 ProjectCleanupService.deleteProject（归属人本人或管理员可删，
 * 内置项目谁都不能删），此处只做入口显隐。参数由后端下发的 publisherId / builtin / admin 提供。
 */
export function canShowDeleteEntry(publisherId: number | undefined, currentUserId: number | undefined,
  isAdmin: boolean, builtin: boolean): boolean {
  if (builtin) {
    return false;
  }
  if (isAdmin) {
    return true;
  }
  return publisherId !== undefined && currentUserId !== undefined && publisherId === currentUserId;
}
