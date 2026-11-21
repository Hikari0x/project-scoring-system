/**
 * 统一日志封装（hilog）。
 * 业务代码不直接打印 console；错误日志带 tag 便于按模块检索。
 * 注意：令牌、密码等敏感信息禁止写入日志。
 */
import { hilog } from '@kit.PerformanceAnalysisKit';

const DOMAIN: number = 0x1A11;
const PREFIX: string = 'Scoring';

export class Logger {
  static info(tag: string, message: string): void {
    hilog.info(DOMAIN, `${PREFIX}/${tag}`, '%{public}s', message);
  }

  static warn(tag: string, message: string): void {
    hilog.warn(DOMAIN, `${PREFIX}/${tag}`, '%{public}s', message);
  }

  static error(tag: string, message: string): void {
    hilog.error(DOMAIN, `${PREFIX}/${tag}`, '%{public}s', message);
  }
}
