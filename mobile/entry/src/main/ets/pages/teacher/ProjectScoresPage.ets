import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { AdminScoreItem, ProjectRouteParams, ProjectView, ScoreView } from '../../model/Types';
import { COLOR } from '../../common/Theme';
import { fmtDateTime } from '../../common/Format';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { PageHeader } from '../../components/PageHeader';
import { ListStateView } from '../../components/ListStateView';

/**
 * 项目评分明细（仅教师）：每位评委的加权总分与各维度分值。
 * - 项目基础信息（F、评分人数）从项目列表读取；明细来自 GET /api/projects/{id}/scores；
 * - 下拉刷新 + 请求序号守卫防竞态；401 自动清理登录态回登录页。
 */
@Entry
@Component
struct ProjectScoresPage {
  @State projectId: number = 0;
  @State project: ProjectView | null = null;
  @State scores: ScoreView[] = [];
  @State loading: boolean = false;
  @State error: string = '';

  private guard: LoadGuard = new LoadGuard();

  aboutToAppear(): void {
    const params = this.getUIContext().getRouter().getParams() as ProjectRouteParams;
    this.projectId = params?.projectId ?? 0;
    this.load();
  }

  private async forceLogout(): Promise<void> {
    await AuthStore.logout();
    this.getUIContext().getRouter().replaceUrl({ url: 'pages/LoginPage' });
  }

  private async load(): Promise<void> {
    if (this.projectId <= 0) {
      this.error = '项目参数缺失';
      return;
    }
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const list: ProjectView[] = await ApiService.listProjects();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.project = list.find((p: ProjectView): boolean => p.id === this.projectId) ?? null;
      this.scores = await ApiService.getProjectScores(this.projectId);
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

  build() {
    Column() {
      PageHeader({
        pageTitle: '评分明细',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '项目不存在或已被删除',
          itemCount: this.project === null ? 0 : 1,
          onRetry: () => {
            this.load();
          }
        }) {
          Column() {
            Column({ space: 6 }) {
              Text(this.project?.title ?? '')
                .fontSize(18)
                .fontWeight(FontWeight.Bold)
                .fontColor(COLOR.text)
              Row({ space: 12 }) {
                Text(`${this.project?.n ?? 0} 人评分`)
                  .fontSize(13)
                  .fontColor(COLOR.textLight)
                Text(`F：${this.project?.F === undefined ? '—' : this.project?.F?.toFixed(1) ?? '—'}`)
                  .fontSize(13)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(COLOR.primary)
              }
              .width('100%')
            }
            .alignItems(HorizontalAlign.Start)
            .width('100%')
            .padding({ left: 16, right: 16, bottom: 8 })

            if (this.scores.length === 0) {
              Column() {
                Text('暂无评分记录')
                  .fontColor(COLOR.textLight)
              }
              .layoutWeight(1)
              .justifyContent(FlexAlign.Center)
              .width('100%')
            } else {
              List({ space: 10 }) {
                ForEach(this.scores, (s: ScoreView) => {
                  ListItem() {
                    Column({ space: 8 }) {
                      Row({ space: 8 }) {
                        Text(s.userName)
                          .fontSize(15)
                          .fontWeight(FontWeight.Medium)
                          .fontColor(COLOR.text)
                          .layoutWeight(1)
                        Text(s.totalScore === undefined ? '—' : s.totalScore.toFixed(1))
                          .fontSize(16)
                          .fontWeight(FontWeight.Bold)
                          .fontColor(COLOR.primary)
                      }
                      .width('100%')
                      ForEach(s.items, (it: AdminScoreItem) => {
                        Row({ space: 8 }) {
                          Text(it.dimensionName)
                            .fontSize(13)
                            .fontColor(COLOR.textLight)
                            .layoutWeight(1)
                          Text(`${it.value}`)
                            .fontSize(13)
                            .fontColor(COLOR.text)
                        }
                        .width('100%')
                      }, (it: AdminScoreItem) => it.dimensionName)
                      if (s.updatedAt) {
                        Text(`更新于 ${fmtDateTime(s.updatedAt)}`)
                          .fontSize(12)
                          .fontColor(COLOR.textLight)
                      }
                    }
                    .width('100%')
                    .padding(14)
                    .backgroundColor(COLOR.card)
                    .borderRadius(12)
                  }
                }, (s: ScoreView) => `${s.projectId}-${s.userId}`)
              }
              .layoutWeight(1)
              .padding({ left: 16, right: 16, bottom: 16 })
            }
          }
          .width('100%')
          .layoutWeight(1)
        }
      }
      .onRefreshing(() => {
        this.load();
      })
      .layoutWeight(1)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
