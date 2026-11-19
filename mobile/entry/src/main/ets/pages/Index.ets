  import { common } from '@kit.AbilityKit';
import { AuthStore } from '../store/AuthStore';
import { Logger } from '../common/Logger';
import { COLOR } from '../common/Theme';

const TAG: string = 'Index';

/**
 * 入口：先初始化登录态，再按身份路由。
 * 未登录 → 登录页；教师 → 教师工作台；学生 → 项目列表。
 * 登录态读取失败时按未登录处理，不让用户卡在空白启动页。
 */
@Entry
@Component
struct Index {
  @State ready: boolean = false;

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext;

  aboutToAppear(): void {
    AuthStore.init(this.context)
      .then(() => {
        this.ready = true;
        this.routeByAuth();
      })
      .catch((err: Error) => {
        Logger.warn(TAG, `登录态初始化失败，按未登录处理: ${err instanceof Error ? err.message : ''}`);
        this.ready = true;
        this.routeByAuth();
      });
  }

  private routeByAuth(): void {
    const router = this.getUIContext().getRouter();
    if (!AuthStore.isLogin) {
      router.replaceUrl({ url: 'pages/LoginPage' });
      return;
    }
    if (AuthStore.role === 'teacher') {
      router.replaceUrl({ url: 'pages/teacher/TeacherWorkbenchPage' });
      return;
    }
    router.replaceUrl({ url: 'pages/ProjectListPage' });
  }

  build() {
    Column() {
      Text(this.ready ? '' : '加载中…')
        .fontSize(16)
        .fontColor(COLOR.textLight)
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
  }
}
