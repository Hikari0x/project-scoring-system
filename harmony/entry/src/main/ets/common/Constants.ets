/**
 * 全局常量：角色、输入约束、超时、Preferences 键名。
 * 与后端校验规则保持一致（LoginRequest / RegisterRequest）。
 */

/** 角色：学生评委 */
export const ROLE_STUDENT: string = 'STUDENT';
/** 角色：教师 */
export const ROLE_TEACHER: string = 'TEACHER';

/** 账号长度上限（后端 ≤20） */
export const USERNAME_MAX: number = 20;
/** 密码长度下限（后端 4~20） */
export const PASSWORD_MIN: number = 4;
/** 密码长度上限 */
export const PASSWORD_MAX: number = 20;

/** 连接超时（毫秒） */
export const CONNECT_TIMEOUT_MS: number = 10000;
/** 读取超时（毫秒） */
export const READ_TIMEOUT_MS: number = 20000;

/** Preferences 存储名 */
export const PREF_STORE_NAME: string = 'scoring_mobile';
/** Preferences 键：JWT */
export const PREF_KEY_TOKEN: string = 'token';
/** Preferences 键：当前用户 JSON */
export const PREF_KEY_USER: string = 'user';
