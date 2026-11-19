import { preferences } from '@kit.ArkData';
import { common } from '@kit.AbilityKit';
import { LoginResponse, UserView } from '../model/Types';
import { Logger } from '../common/Logger';
import { PREF_STORE_NAME, PREF_KEY_TOKEN, PREF_KEY_USER } from '../common/Constants';

const TAG: string = 'AuthStore';

/**
 * 登录态：JWT + 当前用户，持久化到 Preferences。
 * 静态单例：App 启动时 Index 调 init(context)，页面只读。
 * 缓存损坏 / 类型不符时回退未登录，不让本地脏数据阻塞进入应用。
 */
export class AuthStore {
  private static prefs: preferences.Preferences | null = null;
  private static token: string = '';
  private static user: UserView | null = null;

  static async init(context: common.Context): Promise<void> {
    AuthStore.prefs = await preferences.getPreferences(context, { name: PREF_STORE_NAME });
    AuthStore.token = AuthStore.readString(PREF_KEY_TOKEN, '');
    const raw: string = AuthStore.readString(PREF_KEY_USER, '');
    if (raw) {
      try {
        AuthStore.user = JSON.parse(raw) as UserView;
      } catch (err) {
        Logger.warn(TAG, '用户信息缓存损坏，已按未登录处理');
        AuthStore.user = null;
        AuthStore.token = '';
      }
    }
  }

  static get isLogin(): boolean {
    return !!AuthStore.token && !!AuthStore.user;
  }

  static get role(): string {
    return (AuthStore.user?.role ?? '').toLowerCase();
  }

  static get currentUser(): UserView | null {
    return AuthStore.user;
  }

  static get tokenValue(): string {
    return AuthStore.token;
  }

  static async saveLogin(resp: LoginResponse): Promise<void> {
    AuthStore.token = resp.token;
    AuthStore.user = resp.user;
    if (AuthStore.prefs) {
      AuthStore.prefs.putSync(PREF_KEY_TOKEN, resp.token);
      AuthStore.prefs.putSync(PREF_KEY_USER, JSON.stringify(resp.user));
      AuthStore.flushSafely();
    }
  }

  static async logout(): Promise<void> {
    AuthStore.token = '';
    AuthStore.user = null;
    if (AuthStore.prefs) {
      AuthStore.prefs.deleteSync(PREF_KEY_TOKEN);
      AuthStore.prefs.deleteSync(PREF_KEY_USER);
      AuthStore.flushSafely();
    }
  }

  private static readString(key: string, fallback: string): string {
    if (!AuthStore.prefs) {
      return fallback;
    }
    const raw: preferences.ValueType = AuthStore.prefs.getSync(key, fallback);
    return typeof raw === 'string' ? raw : fallback;
  }

  private static flushSafely(): void {
    try {
      AuthStore.prefs?.flushSync();
    } catch (err) {
      Logger.warn(TAG, 'Preferences 落盘失败，登录态可能在重启后丢失');
    }
  }
}
