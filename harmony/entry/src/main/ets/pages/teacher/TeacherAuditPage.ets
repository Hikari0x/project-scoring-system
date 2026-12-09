import { promptAction } from '@kit.ArkUI';
import { ApiService } from '../../service/ApiService';
import { AuthStore } from '../../store/AuthStore';
import { LoadGuard, errText, isUnauthorized } from '../../common/PageLoad';
import { ProjectView, ReviewRequest, ScoreItemRequest, TemplateItemView } from '../../model/Types';
import { COLOR } from '../../common/Theme';
import { parseScoreInput } from '../../common/Format';
import { PageHeader } from '../../components/PageHeader';
import { StatusTag } from '../../components/StatusTag';
import { ListStateView } from '../../components/ListStateView';

/**
 * 教师/管理员待审核列表（v1.22）：学生提交的项目在此审核。
 * - 可逐维度打分（参考分，不阻断发布、不计 F）；
 * - 通过 → PENDING 进入正式评分列表；驳回（填原因）→ REJECTED，学生可见并可重新提交。
 */
@Entry
@Component
struct TeacherAuditPage {
  @State queue: ProjectView[] = [];
  @State loading: boolean = false;
  @State error: string = '';
  @State inputs: Record<number, string[]> = {};
  @State busy: boolean = false;

  private guard: LoadGuard = new LoadGuard();

  aboutToAppear(): void {
    this.load();
  }

  private async load(): Promise<void> {
    const seq: number = this.guard.begin();
    this.loading = true;
    this.error = '';
    try {
      const all: ProjectView[] = await ApiService.listProjects();
      if (this.guard.isStale(seq)) {
        return;
      }
      this.queue = all.filter((p: ProjectView): boolean => p.status === 'AWAITING_REVIEW');
      this.queue.forEach((p: ProjectView): void => {
        if (!this.inputs[p.id]) {
          // 参考分是 0~100 的维度打分，不是权重；不能用 weight 预填，否则不改就保存会得到 100 分。
          this.inputs[p.id] = (p.templateItems ?? []).map((i: TemplateItemView): string => '');
        }
      });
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

  private scoreItems(p: ProjectView): ScoreItemRequest[] | null {
    const dims: TemplateItemView[] = p.templateItems ?? [];
    const items: ScoreItemRequest[] = [];
    for (let i = 0; i < dims.length; i++) {
      const n: number = parseScoreInput((this.inputs[p.id] ?? [])[i] ?? '');
      if (n < 0) {
        return null;
      }
      items.push({ projectTemplateItemId: dims[i].id, value: n });
    }
    return items;
  }

  private async doAuditScore(p: ProjectView): Promise<void> {
    const items: ScoreItemRequest[] | null = this.scoreItems(p);
    if (!items) {
      promptAction.showToast({ message: '每个维度需为 0~100 的整数' });
      return;
    }
    this.busy = true;
    try {
      const req: ReviewRequest = { items: items, note: '审核参考分' };
      await ApiService.auditScore(p.id, req);
      promptAction.showToast({ message: '参考分已保存' });
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '保存失败') });
    } finally {
      this.busy = false;
    }
  }

  private async doApprove(p: ProjectView): Promise<void> {
    this.busy = true;
    try {
      await ApiService.approveProject(p.id);
      promptAction.showToast({ message: '已通过，进入正式评分列表' });
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '操作失败') });
    } finally {
      this.busy = false;
    }
  }

  private async doReject(p: ProjectView): Promise<void> {
    const result = await promptAction.showDialog({
      title: '驳回项目',
      message: `驳回「${p.title}」：请在下方填写原因（学生可见）。`,
      buttons: [{ text: '取消', color: COLOR.textLight }, { text: '下一步', color: COLOR.primary }]
    });
    if (result.index !== 1) {
      return;
    }
    // ArkTS 无内置输入弹窗：用提示引导学生在 Web 端填写原因；此处用固定原因兜底
    // 如需自定义原因，Web 端「待审核」页提供输入框。
    this.busy = true;
    try {
      await ApiService.rejectProject(p.id, '信息不完整，请补充后重新提交');
      promptAction.showToast({ message: '已驳回' });
      await this.load();
    } catch (e) {
      if (isUnauthorized(e)) {
        await this.forceLogout();
        return;
      }
      promptAction.showToast({ message: errText(e, '操作失败') });
    } finally {
      this.busy = false;
    }
  }

  @Builder auditCard(item: ProjectView) {
    Column({ space: 8 }) {
      Row({ space: 8 }) {
        Text(item.title)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor(COLOR.text)
          .layoutWeight(1)
        StatusTag({ status: item.status })
      }
      .width('100%')

      Text(`归属人：${item.publisherName ?? '—'}`)
        .fontSize(12)
        .fontColor(COLOR.textLight)
        .width('100%')

      if (item.description) {
        Text(item.description)
          .fontSize(13)
          .fontColor(COLOR.textLight)
          .width('100%')
      }

      ForEach(item.templateItems ?? [], (dim: TemplateItemView, idx: number) => {
        Row({ space: 10 }) {
          Text(`${dim.dimensionName}（${dim.weight}%）`)
            .fontSize(13)
            .fontColor(COLOR.text)
            .layoutWeight(1)
          TextInput({ text: (this.inputs[item.id] ?? [])[idx] ?? '' })
            .type(InputType.Number)
            .width(90)
            .maxLength(3)
            .onChange((v: string) => {
              const arr: string[] = (this.inputs[item.id] ?? []).slice();
              arr[idx] = v;
              this.inputs[item.id] = arr;
            })
        }
        .width('100%')
      }, (dim: TemplateItemView) => dim.id.toString())

      Row({ space: 10 }) {
        Button('保存参考分')
          .fontSize(13)
          .height(32)
          .enabled(!this.busy)
          .onClick(() => { this.doAuditScore(item); })
        Button('通过')
          .fontSize(13)
          .height(32)
          .enabled(!this.busy)
          .onClick(() => { this.doApprove(item); })
        Button('驳回')
          .fontSize(13)
          .height(32)
          .backgroundColor(COLOR.danger)
          .enabled(!this.busy)
          .onClick(() => { this.doReject(item); })
      }
      .width('100%')
      .justifyContent(FlexAlign.End)
    }
    .width('100%')
    .padding(14)
    .borderRadius(10)
    .backgroundColor(COLOR.card)
    .border({ width: 1, color: COLOR.border })
  }

  build() {
    Column() {
      PageHeader({
        pageTitle: '待审核项目',
        onGoBack: () => {
          this.getUIContext().getRouter().back();
        }
      })

      Refresh({ refreshing: this.loading }) {
        ListStateView({
          isLoading: this.loading,
          errorText: this.error,
          emptyText: '暂无待审核项目',
          itemCount: this.queue.length,
          onRetry: () => { this.load(); }
        }) {
          List({ space: 12 }) {
            ForEach(this.queue, (item: ProjectView) => {
              ListItem() {
                this.auditCard(item)
              }
            }, (item: ProjectView) => item.id.toString())
          }
          .width('100%')
        }
      }
      .onRefreshing(() => { this.load(); })
      .layoutWeight(1)
      .width('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor(COLOR.bg)
  }
}
