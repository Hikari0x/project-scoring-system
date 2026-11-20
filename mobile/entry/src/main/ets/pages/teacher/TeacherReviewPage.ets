import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import {
  ProjectRouteParams,
  ProjectView,
  ReviewRequest,
  ScoreItemRequest,
  TemplateItemView
} from '../../model/Types';
import { COLOR } from '../../common/Theme';
import { parseScoreInput } from '../../common/Format';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { PageHeader } from '../../components/PageHeader';
import { ListStateView } from '../../components/ListStateView';

/**
 * 教师内部评测（IMPORTED / IN_REVIEW 项目）。
 * 按项目维度快照逐维度打分（0~100）+ 评测意见：
 * 加权总分 ≥60 发布到测试列表（PENDING），<60 驳回可重评（回 IMPORTED）。
 * 评测分仅教师可见，不计入最终成绩。
 */
@Entry
@Component
struct TeacherReviewPage {
  @State projectId: number = 0;
  @State project: ProjectView | null = null;
  @State inputs: string[] = [];
  @State note: string = '';
  @State loading: boolean = false;
  @State submitting: boolean = false;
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
      const found = list.find((p: ProjectView): boolean => p.id === this.projectId) ?? null;
      if (this.guard.isStale(seq)) {
        return;
      }
      if (!found) {
        this.error = '项目不存在或已被删除';
        return;
      }
      this.project = found;
      this.inputs = found.templateItems?.map((i: TemplateItemView): string => '') ?? [];
      this.note = found.reviewNote ?? '';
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

  private async doReview(): Promise<void> {
    const p = this.project;
    if (!p || this.submitting) {
      return;
    }
    const dims = p.templateItems ?? [];
    const items: ScoreItemRequest[] = [];
    for (let i = 0; i < dims.length; i++) {
      const n: number = parseScoreInput(this.inputs[i] ?? '');
      if (n < 0) {
        this.error = '每个维度都需在 0~100 之间打分';
        return;
      }
      const it: ScoreItemRequest = { projectTemplateItemId: dims[i].id, value: n };
      items.push(it);
    }
    this.submitting = true;
    this.error = '';
    try {
      const trimmedNote: string = this.note.trim();
      const req: ReviewRequest = {
        items: items,
        note: trimmedNote.length > 0 ? trimmedNote : undefined
      };
      const updated: ProjectView = await ApiService.reviewProject(p.id, req);
      promptAction.showToast({
        message: updated.status === 'PENDING' ? '评测通过，已发布到测试列表' : '评测未达标，已驳回（可重评）'
      });
      this.getUIContext().getRouter().back();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      this.error = errText(e, '评测失败');
    } finally {
      this.submitting = false;
    }
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: '内部评测',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      ListStateView({
        isLoading: this.loading,
        errorText: this.error,
        emptyText: '项目不存在或已被删除',
        itemCount: this.project === null ? 0 : 1,
        onRetry: () => {
          this.load();
        }
      }) {
        Scroll() {
          Column({ space: 14 }) {
            Text(this.project?.title ?? '')
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .fontColor(COLOR.text)
              .width('100%')
            Text('教师按模板逐维度打分（0~100），加权总分 ≥60 发布到测试列表，<60 驳回可重评。评测分仅教师可见，不计入最终成绩。')
              .fontSize(13)
              .fontColor(COLOR.textLight)
              .width('100%')
            if (this.project?.reviewScore !== undefined) {
              Text(`当前评测分：${this.project?.reviewScore?.toFixed(1) ?? '—'}`)
                .fontSize(13)
                .fontColor(COLOR.textLight)
                .width('100%')
            }

            ForEach(this.project?.templateItems ?? [], (item: TemplateItemView, idx: number) => {
              Row({ space: 10 }) {
                Text(`${item.dimensionName}（权重 ${item.weight}%）`)
                  .fontSize(14)
                  .fontColor(COLOR.text)
                  .layoutWeight(1)
                TextInput({ text: this.inputs[idx] ?? '', placeholder: '0~100' })
                  .type(InputType.Number)
                  .width(110)
                  .maxLength(3)
                  .onChange((v: string) => {
                    const arr: string[] = this.inputs.slice();
                    arr[idx] = v;
                    this.inputs = arr;
                    this.error = '';
                  })
              }
              .width('100%')
            }, (item: TemplateItemView) => item.id.toString())

            Column({ space: 6 }) {
              Text('评测意见（驳回时建议填写）')
                .fontSize(13)
                .fontColor(COLOR.textLight)
              TextArea({ text: this.note, placeholder: '选填' })
                .height(64)
                .onChange((v: string) => {
                  this.note = v;
                })
            }
            .alignItems(HorizontalAlign.Start)
            .width('100%')

            if (this.error) {
              Text(this.error)
                .fontSize(13)
                .fontColor(COLOR.danger)
                .width('100%')
            }

            Button(this.submitting ? '提交中…' : '提交评测')
              .width('100%')
              .backgroundColor(COLOR.primary)
              .enabled(!this.submitting)
              .onClick(() => { this.doReview(); })
          }
          .width('100%')
          .padding({ left: 16, right: 16, bottom: 24 })
        }
        .layoutWeight(1)
        .width('100%')
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
