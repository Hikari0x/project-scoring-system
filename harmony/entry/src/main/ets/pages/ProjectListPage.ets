import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../service/ApiService';
import { AuthStore } from '../store/AuthStore';
import { LoadGuard, errText, isUnauthorized } from '../common/PageLoad';
import { ProjectRouteParams, ProjectView } from '../model/Types';
import { StatusTag } from '../components/StatusTag';
import { ListStateView } from '../components/ListStateView';
import { COLOR } from '../common/Theme';
import { contentKey, fHintOf, fmtScore } from '../common/Format';

const POLL_INTERVAL_MS: number = 10000;

/**
 * 项目测试列表（学生视角，仅已发布项目）。
 * - 下拉刷新 + 10s 轮询（与 Web 学生端实时同步项目状态/F）+ 请求序号守卫防竞态；
 * - 401（登录过期）自动清理登录态并回登录页；
 * - 空态 / 错误态 / 首屏加载分别有对应展示；退出登录二次确认防误触。
 */
@Entry
@Component
struct ProjectListPage {
  @State projects: ProjectView[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();
  private pollTimer: number = -1;

  onPageShow(): void {
    this.load();
    this.stopPolling();
    this.pollTimer = setInterval(() => {
      this.load();
    }, POLL_INTERVAL_MS);
  }

  onPageHide(): void {
    this.stopPolling();
  }

  private stopPolling(): void {
    if (this.pollTimer !== -1) {
      clearInterval(this.pollTimer);
      this.pollTimer = -1;
    }
  }

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const data: ProjectView[] = await ApiService.listProjects();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.projects = data;
    } catch (e) {
      if (this.guard.isStale(seq)) {
        return;
      }
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.error = errText(e, '加载失败');
    } finally {
      if (!this.guard.isStale(seq)) {
        this.loading = false;
      }
    }
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async confirmLogout(): Promise<void> {
    const result = await promptAction.showDialog({
      title: '退出登录？',
      message: '退出后需重新登录才能查看项目列表。',
      buttons: [
        { text: '取消', color: COLOR.textLight },
        { text: '退出', color: COLOR.danger }
      ]
    });
    if (result.index === 1) {
      await this.forceLogout();
    }
  }

  private openDetail(id: number): void {
    const params: ProjectRouteParams = { projectId: id };
    this.getUIContext().getRouter().pushUrl({ url: 'pages/ProjectDetailPage', params: params });
  }

  /** F 后状态提示：复用 Format.fHintOf（与 Web Score.vue 同源，ohosTest 可测） */
  private fHint(item: ProjectView): string {
    return fHintOf(item.status, item.F !== undefined);
  }

  /** 截止时间格式化：后端 LocalDateTime 带微秒，只展示到分钟（YYYY-MM-DD HH:mm） */
  private fmtDeadline(s?: string): string {
    return s ? String(s).replace('T', ' ').slice(0, 16) : '';
  }

  build() {
    Column() {
      // 页头拆两行：窄屏下「我的项目 / 我的得分 / 退出」不会被挤出屏幕
      Column({ space: 8 }) {
        Row() {
          Text('项目测试与评分')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor(COLOR.text)
          Text(AuthStore.currentUser?.username ?? '')
            .fontSize(14)
            .fontColor(COLOR.textLight)
            .layoutWeight(1)
            .textAlign(TextAlign.End)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
          Text('退出')
            .fontSize(14)
            .fontColor(COLOR.primary)
            .margin({ left: 12 })
            .onClick(() => { this.confirmLogout(); })
        }
        .width('100%')

        Row({ space: 20 }) {
          Text('我的项目')
            .fontSize(14)
            .fontColor(COLOR.primary)
            .onClick(() => { this.getUIContext().getRouter().pushUrl({ url: 'pages/student/MyProjectsPage' }); })
          Text('我的得分')
            .fontSize(14)
            .fontColor(COLOR.primary)
            .onClick(() => { this.getUIContext().getRouter().pushUrl({ url: 'pages/MinePage' }); })
        }
        .width('100%')
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 12 })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '暂无已发布的测试项目',
          itemCount: this.projects.length,
          onRetry: () => {
            this.load();
          }
        }) {
          List({ space: 12 }) {
            ForEach(this.projects, (item: ProjectView) => {
              ListItem() {
                this.ProjectCard(item)
              }
            }, (item: ProjectView) => contentKey(item))
          }
          .layoutWeight(1)
          .padding({ left: 16, right: 16, bottom: 16 })
        }
      }
      .onRefreshing(() => { this.load(); })
      .layoutWeight(1)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }

  @Builder ProjectCard(item: ProjectView) {
    Column({ space: 8 }) {
      Row({ space: 10 }) {
        Text(item.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        StatusTag({ status: item.status })
        Text(`（${item.n} 人评分）`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      .width('100%')
      if (item.description) {
        Text(item.description)
          .fontSize(14)
          .fontColor(COLOR.textLight)
          .maxLines(2)
      }
      Flex({ direction: FlexDirection.Row, wrap: FlexWrap.Wrap }) {
        Text('项目最终成绩 F：')
          .fontSize(14)
          .fontColor(COLOR.textLight)
          .margin({ right: 8 })
        Text(fmtScore(item.F))
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(COLOR.primary)
          .margin({ right: 8 })
        Text(this.fHint(item))
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      .width('100%')
      if (item.status === 'SCORING' && item.scoringDeadline) {
        Text(`评分截止：${this.fmtDeadline(item.scoringDeadline)}（到期自动结束）`)
          .fontSize(13)
          .fontColor(COLOR.textLight)
      }
      if (item.runStatus) {
        Row({ space: 8 }) {
          Text('沙箱：')
            .fontSize(14)
            .fontColor(COLOR.textLight)
          StatusTag({ status: item.runStatus })
        }
      }
    }
    .width('100%')
    .padding(14)
    .backgroundColor(COLOR.card)
    .borderRadius(12)
    .onClick(() => { this.openDetail(item.id); })
  }
}
